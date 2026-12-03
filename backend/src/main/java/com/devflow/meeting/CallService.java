package com.devflow.meeting;

import com.devflow.activity.ActivityService;
import com.devflow.auth.AccessPolicy;
import com.devflow.auth.ProjectPermission;
import com.devflow.chat.ChatService;
import com.devflow.common.ConflictException;
import com.devflow.common.CurrentUser;
import com.devflow.common.Ids;
import com.devflow.common.TimeSource;
import com.devflow.common.TooManyRequestsException;
import com.devflow.live.LiveUpdates;
import com.devflow.project.Project;
import com.devflow.project.ProjectService;
import com.devflow.user.User;
import com.devflow.user.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Starting a call on the project's call link (meetings.start_call: everyone on the project by
 * default, viewers too). DevFlow announces it, and that's all it knows: who started a call and
 * when, not who joined it or whether it is still going. The video itself is in Meet, Teams, Zoom or
 * Jitsi.
 *
 * Starting a call:
 *   - posts "Daniel started a call." with a Join button in the project group (DevFlow Bot)
 *   - records it in the activity feed
 *   - tells the open pages of everyone who sees Meetings (live "call.started"; a toast with Join).
 *     Nothing is stored for people who aren't online: an old "call started" notice is only noise,
 *     and the project group shows the message.
 * One call per project every {@link #COOLDOWN}, so nobody can spam the team with it.
 */
@Service
public class CallService {

    static final Duration COOLDOWN = Duration.ofMinutes(3);

    private final ProjectCallRepository calls;
    private final ProjectService projects;
    private final AccessPolicy access;
    private final ChatService chat;
    private final ActivityService activity;
    private final LiveUpdates live;
    private final CurrentUser currentUser;
    private final UserRepository users;
    private final TimeSource time;

    public CallService(ProjectCallRepository calls, ProjectService projects, AccessPolicy access, ChatService chat,
            ActivityService activity, LiveUpdates live, CurrentUser currentUser, UserRepository users,
            TimeSource time) {
        this.calls = calls;
        this.projects = projects;
        this.access = access;
        this.chat = chat;
        this.activity = activity;
        this.live = live;
        this.currentUser = currentUser;
        this.users = users;
        this.time = time;
    }

    @Transactional
    public CallResponse start(String projectId) {
        Project project = projects.requireForUpdate(projectId); // one start at a time per project
        access.requireModule(project, ProjectPermission.VIEW_MEETINGS);
        access.require(project, ProjectPermission.START_CALLS, "Your role can’t start calls in this project.");
        String url = project.getMeetingUrl();
        if (!MeetingLinks.isAllowed(url)) {
            throw new ConflictException(project.getName()
                    + " has no call link yet. Its Project Manager, a manager or an admin can add one in Settings.");
        }
        Instant now = time.now();
        Optional<ProjectCall> last = calls.findFirstByProjectIdOrderByStartedAtDesc(project.getId());
        if (last.isPresent() && last.get().getStartedAt().plus(COOLDOWN).isAfter(now)) {
            throw tooSoon(last.get(), now);
        }

        // "cl": ids are at most 40 characters (prefix, dash and a UUID).
        ProjectCall call = calls.save(new ProjectCall(Ids.newId("cl"), project.getId(), currentUser.id(), url, now));
        String name = currentUser.user().getName();
        chat.postToProjectGroup(project.getId(), name + " started a call.", url);
        activity.record(project.getId(), "call", "started a call", "", null);
        CallResponse started = CallResponse.from(call, name);
        live.callStarted(started);
        return started;
    }

    /** The project's last call, if anyone started one (for "Daniel started a call 5 min ago"). */
    @Transactional(readOnly = true)
    public Optional<CallResponse> latest(String projectId) {
        projects.requireVisible(projectId, ProjectPermission.VIEW_MEETINGS);
        return calls.findFirstByProjectIdOrderByStartedAtDesc(projectId)
                .map(call -> CallResponse.from(call, users.findById(call.getStartedBy()).map(User::getName)
                        .orElse("Someone")));
    }

    private TooManyRequestsException tooSoon(ProjectCall last, Instant now) {
        String who = last.getStartedBy().equals(currentUser.id()) ? "You"
                : users.findById(last.getStartedBy()).map(User::getName).orElse("Someone");
        long ago = Math.max(0, Duration.between(last.getStartedAt(), now).toMinutes());
        String when = ago == 0 ? "just now" : ago == 1 ? "a minute ago" : ago + " minutes ago";
        Duration wait = Duration.between(now, last.getStartedAt().plus(COOLDOWN));
        return new TooManyRequestsException(who + " started a call " + when + ". Join that one, or start a new one in "
                + minutes(wait) + ".", wait);
    }

    /** "1 minute", "3 minutes" (rounded up). */
    private static String minutes(Duration duration) {
        long minutes = Math.max(1, (duration.toSeconds() + 59) / 60);
        return minutes + (minutes == 1 ? " minute" : " minutes");
    }
}
