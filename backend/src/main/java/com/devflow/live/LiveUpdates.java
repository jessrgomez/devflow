package com.devflow.live;

import com.devflow.bug.BugResponses.BugSummary;
import com.devflow.chat.ChatResponses.ChannelResponse;
import com.devflow.chat.ChatResponses.MessageResponse;
import com.devflow.handoff.HandoffResponse;
import com.devflow.integration.GitLinkResponse;
import com.devflow.notification.NotificationResponse;
import com.devflow.project.ProjectResponse;
import com.devflow.qa.TestCaseResponse;
import com.devflow.qa.TestResultResponse;
import com.devflow.release.DeploymentResponse;
import com.devflow.release.ReleaseResponse;
import com.devflow.task.TaskResponse;
import com.devflow.user.UserResponse;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * The changes the services announce to open browsers. Each method is one event
 * type; the frontend handles them in src/services/liveService.js and in the
 * views that show the data.
 *
 * A project's changes go to the people who can see it (its members, admins and managers;
 * LiveConnections filters them).
 * Notifications and read state go only to the user they belong to (their other tabs).
 * Nothing is sent until the transaction commits, so a change that fails is never announced.
 */
@Component
public class LiveUpdates {

    /** data of "conversation.read": the conversation as the frontend names it ({ type, id }). */
    public record ConversationRead(String type, String id, Instant lastReadAt) {
    }

    /** data of "notifications.read". */
    public record NotificationsRead(List<String> ids) {
    }

    private final ApplicationEventPublisher events;

    public LiveUpdates(ApplicationEventPublisher events) {
        this.events = events;
    }

    public void taskSaved(TaskResponse task) {
        toEveryone("task.saved", task.projectId(), task);
    }

    /** A bug's details, workflow status or attachments changed (its task is announced with task.saved). */
    public void bugSaved(BugSummary bug) {
        toEveryone("bug.saved", bug.projectId(), bug);
    }

    /**
     * The user was taken off a project: they no longer receive its updates, so this tells their
     * browsers to load their projects and permissions again.
     */
    public void accessChanged(String userId) {
        toUser(userId, "access.changed", null, null);
    }

    public void projectSaved(ProjectResponse project) {
        toEveryone("project.saved", project.id(), project);
    }

    public void testCaseSaved(TestCaseResponse testCase) {
        toEveryone("testCase.saved", testCase.projectId(), testCase);
    }

    public void testResultSaved(TestResultResponse result) {
        toEveryone("testResult.saved", result.projectId(), result);
    }

    public void releaseSaved(ReleaseResponse release) {
        toEveryone("release.saved", release.projectId(), release);
    }

    public void deploymentRecorded(DeploymentResponse deployment) {
        toEveryone("deployment.created", deployment.projectId(), deployment);
    }

    /** A story's or task's Dev → QA handoff was written (bugs have none, so projects.view is enough). */
    public void handoffSaved(HandoffResponse handoff) {
        toEveryone("handoff.saved", handoff.projectId(), handoff);
    }

    /** A commit or pull request that mentions a task was linked to it (GitHub webhook). */
    public void gitLinked(GitLinkResponse link) {
        toEveryone("git.linked", link.projectId(), link);
    }

    /** A meeting was scheduled, changed or cancelled (cancelledAt set): to whoever sees Meetings. */
    public void meetingSaved(com.devflow.meeting.MeetingResponse meeting) {
        toEveryone("meeting.saved", meeting.projectId(), meeting);
    }

    /**
     * Work was linked to or unlinked from a meeting: open pages reload its list (and a task's meetings)
     * with their own access, so only the meeting's id goes out.
     */
    public void meetingWorkItemsChanged(String projectId, String meetingId) {
        toEveryone("meeting.work_items", projectId, java.util.Map.of("meetingId", meetingId));
    }

    /**
     * A Daily Standup, Bug Review or Sprint Review section changed (part: standup, bug_review or
     * sprint_review): open pages reload it with their own access, so only the meeting's id goes out.
     */
    public void meetingWorkflowChanged(String projectId, String meetingId, String part) {
        toEveryone("meeting.workflow", projectId, java.util.Map.of("meetingId", meetingId, "part", part));
    }

    /**
     * Files were attached to a meeting or removed from it: open pages reload its list with their own
     * access, so only the meeting's id goes out.
     */
    public void meetingAttachmentsChanged(String projectId, String meetingId) {
        toEveryone("meeting.attachments", projectId, java.util.Map.of("meetingId", meetingId));
    }

    /**
     * A meeting's minutes changed (written, published, revised, archived, an action item's progress, a
     * document uploaded or removed): open pages reload them with their own access.
     */
    public void meetingMinutesChanged(String projectId, String meetingId) {
        toEveryone("meeting.minutes", projectId, java.util.Map.of("meetingId", meetingId));
    }

    /**
     * The project's decision log changed (a decision recorded, edited or its status changed, or minutes
     * published): open Decision Logs reload it with their own access, so nothing of it goes out. A
     * "meeting." event, so only people who see Meetings get it (LiveConnections).
     */
    public void meetingDecisionsChanged(String projectId) {
        toEveryone("meeting.decisions", projectId, java.util.Map.of("projectId", projectId));
    }

    /**
     * The project's meeting templates changed (one saved or deleted): open lists and schedule forms reload
     * them. A "meeting." event, so only people who see Meetings get it (LiveConnections).
     */
    public void meetingTemplatesChanged(String projectId) {
        toEveryone("meeting.templates", projectId, java.util.Map.of("projectId", projectId));
    }

    /** Someone started a call on the project's call link: open pages offer "Join". */
    public void callStarted(com.devflow.meeting.CallResponse call) {
        toEveryone("call.started", call.projectId(), call);
    }

    /** A private channel is announced to its members only. */
    public void channelCreated(ChannelResponse channel) {
        toChannel("channel.created", channel, channel);
    }

    /**
     * A private channel's members changed: the members get the channel (new members see it appear),
     * and the people taken off it are told to drop it.
     */
    public void channelMembersChanged(ChannelResponse channel, Set<String> removedIds) {
        toChannel("channel.saved", channel, channel);
        if (!removedIds.isEmpty()) {
            events.publishEvent(new LiveEvent("channel.removed", channel.projectId(),
                    new ChannelRemoved(channel.id(), channel.projectId()), null, Set.copyOf(removedIds)));
        }
    }

    /** @param channel the message's channel, or null for a ticket discussion (open to the project) */
    public void messagePosted(MessageResponse message, ChannelResponse channel) {
        if (channel == null) {
            toEveryone("message.created", message.projectId(), message);
        } else {
            toChannel("message.created", channel, message);
        }
    }

    /** data of "channel.removed". */
    public record ChannelRemoved(String id, String projectId) {
    }

    private void toChannel(String type, ChannelResponse channel, Object data) {
        Set<String> audience = channel.isPrivate() ? Set.copyOf(channel.memberIds()) : null;
        events.publishEvent(new LiveEvent(type, channel.projectId(), data, null, audience));
    }

    /** The reader's other tabs clear the conversation's unread count. */
    public void conversationRead(String userId, String projectId, String type, String id, Instant lastReadAt) {
        toUser(userId, "conversation.read", projectId, new ConversationRead(type, id, lastReadAt));
    }

    public void notificationCreated(NotificationResponse notification) {
        toUser(notification.userId(), "notification.created", notification.projectId(), notification);
    }

    public void notificationsRead(String userId, List<String> ids) {
        toUser(userId, "notifications.read", null, new NotificationsRead(ids));
    }

    /** Someone was added or their profile, role or active state changed (the people list). */
    /** The workspace's name or session timeout changed (every open page shows the name). */
    public void workspaceSaved(Object workspace) {
        toEveryone("workspace.saved", null, workspace);
    }

    public void userSaved(UserResponse user) {
        toEveryone("user.saved", null, user);
    }

    /**
     * The role permission matrix changed: every open page reloads its session and project
     * permissions (and leaves a page it can no longer show).
     */
    public void permissionsChanged() {
        toEveryone("permissions.changed", null, null);
    }

    /**
     * The account was deactivated, its password changed or reset, or its role changed:
     * its open connections are closed if their session is no longer valid, or told to
     * re-read the session (new permissions) if it is.
     */
    public void accountChanged(String userId) {
        events.publishEvent(new LiveEvent.AccountChanged(userId));
    }

    /** These phones' sign-ins ended (signed out, revoked, expired): their open connections close. */
    public void deviceSessionsEnded(List<String> sessionIds) {
        events.publishEvent(new LiveEvent.DeviceSessionsEnded(List.copyOf(sessionIds)));
    }

    private void toEveryone(String type, String projectId, Object data) {
        events.publishEvent(new LiveEvent(type, projectId, data, null));
    }

    private void toUser(String userId, String type, String projectId, Object data) {
        events.publishEvent(new LiveEvent(type, projectId, data, userId));
    }
}
