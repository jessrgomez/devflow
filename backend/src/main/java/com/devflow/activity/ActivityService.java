package com.devflow.activity;

import com.devflow.common.CurrentUser;
import com.devflow.common.Ids;
import com.devflow.common.TimeSource;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ActivityService {

    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 100;

    private final ActivityRepository activity;
    private final CurrentUser currentUser;
    private final TimeSource time;

    /** A task's status moves, oldest first (see TaskService for how they're read). */
    public List<Activity> statusMoves(String projectId, String taskKey) {
        return activity.findStatusMoves(projectId, taskKey);
    }

    public ActivityService(ActivityRepository activity, CurrentUser currentUser, TimeSource time) {
        this.activity = activity;
        this.currentUser = currentUser;
        this.time = time;
    }

    /** Records something the signed-in user did, in the caller's transaction. */
    public void record(String projectId, String type, String action, String target, String detail, String excerpt) {
        activity.save(new Activity(Ids.newId("a"), projectId, type, currentUser.id(), action, target, detail, excerpt,
                time.now()));
    }

    public void record(String projectId, String type, String action, String target, String detail) {
        record(projectId, type, action, target, detail, null);
    }

    /** Records something CI or an integration did: there is no DevFlow user (the feed shows "CI"). */
    public void recordAutomated(String projectId, String type, String action, String target, String detail) {
        activity.save(new Activity(Ids.newId("a"), projectId, type, null, action, target, detail, null, time.now()));
    }

    /** The project's newest entries first. {@code limit} is clamped to 1..100. */
    @Transactional(readOnly = true)
    public List<ActivityResponse> latest(String projectId, int limit) {
        int size = Math.clamp(limit, 1, MAX_LIMIT);
        return activity.findByProjectIdOrderByCreatedAtDesc(projectId, PageRequest.of(0, size)).stream()
                .map(ActivityResponse::from)
                .toList();
    }
}
