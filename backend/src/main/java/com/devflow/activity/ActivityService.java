package com.devflow.activity;

import com.devflow.common.CurrentUser;
import com.devflow.common.Ids;
import com.devflow.common.TimeSource;
import com.devflow.auth.ProjectPermission;
import com.devflow.task.Task;
import com.devflow.task.TaskMeta;
import com.devflow.task.TaskRepository;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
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
    private final TaskRepository tasks;

    /** A task's status moves, oldest first (see TaskService for how they're read). */
    public List<Activity> statusMoves(String projectId, String taskKey) {
        return activity.findStatusMoves(projectId, taskKey);
    }

    public ActivityService(ActivityRepository activity, CurrentUser currentUser, TimeSource time,
            TaskRepository tasks) {
        this.tasks = tasks;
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

    /**
     * Records something the signed-in user did about one meeting (type "meeting"): it's in the project's
     * feed and in the meeting's history.
     */
    public void recordForMeeting(String projectId, String meetingId, String action, String target, String detail) {
        activity.save(new Activity(Ids.newId("a"), projectId, "meeting", currentUser.id(), action, target, detail,
                null, meetingId, time.now()));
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

    /**
     * The newest entries someone with these permissions in the project may see: entries about a
     * module they can't see (a test case, a release, a channel or comment, a bug) are left out.
     */
    @Transactional(readOnly = true)
    public List<ActivityResponse> latest(String projectId, int limit, Set<ProjectPermission> permissions) {
        int size = Math.clamp(limit, 1, MAX_LIMIT);
        boolean all = permissions.containsAll(List.of(ProjectPermission.VIEW_BUGS, ProjectPermission.VIEW_QA,
                ProjectPermission.VIEW_CHAT, ProjectPermission.VIEW_RELEASES, ProjectPermission.VIEW_MEETINGS));
        if (all) {
            return latest(projectId, size);
        }
        Set<String> bugKeys = tasks.findByProjectIdOrderByNumberAsc(projectId).stream()
                .filter(task -> TaskMeta.BUG.equals(task.getType()))
                .map(Task::getKey)
                .collect(Collectors.toSet());
        return activity.findByProjectIdOrderByCreatedAtDesc(projectId, PageRequest.of(0, MAX_LIMIT)).stream()
                .filter(entry -> permissions.contains(viewFor(entry, bugKeys))
                        && (!bugKeys.contains(entry.getTarget()) || permissions.contains(ProjectPermission.VIEW_BUGS)))
                .limit(size)
                .map(ActivityResponse::from)
                .toList();
    }

    /** The view key an entry needs (see latest): its module's, or projects.view. */
    static ProjectPermission viewFor(Activity entry, Set<String> bugKeys) {
        String type = Objects.requireNonNullElse(entry.getType(), "");
        String action = Objects.requireNonNullElse(entry.getAction(), "");
        String target = Objects.requireNonNullElse(entry.getTarget(), "");
        if ("meeting".equals(type) || "call".equals(type)) {
            return ProjectPermission.VIEW_MEETINGS;
        }
        if ("comment".equals(type) || target.startsWith("#")) {
            return ProjectPermission.VIEW_CHAT;
        }
        if (type.startsWith("test_") || TEST_CASE_KEY.matcher(target).matches()) {
            return ProjectPermission.VIEW_QA;
        }
        if ("deploy".equals(type) || action.contains("release")) {
            return ProjectPermission.VIEW_RELEASES;
        }
        if (bugKeys.contains(target)) {
            return ProjectPermission.VIEW_BUGS;
        }
        return ProjectPermission.VIEW;
    }

    private static final java.util.regex.Pattern TEST_CASE_KEY = java.util.regex.Pattern.compile("TC-\\d+");
}
