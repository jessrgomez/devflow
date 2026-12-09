package com.devflow.notification;

import com.devflow.auth.ProjectPermission;
import com.devflow.auth.ProjectPermissions;
import com.devflow.auth.RoleGrantsStore;
import com.devflow.common.CurrentUser;
import com.devflow.common.Ids;
import com.devflow.common.TimeSource;
import com.devflow.live.LiveUpdates;
import com.devflow.project.Project;
import com.devflow.task.Task;
import com.devflow.task.TaskMeta;
import com.devflow.task.TaskRepository;
import com.devflow.project.ProjectRepository;
import com.devflow.project.ProjectService;
import com.devflow.user.User;
import com.devflow.user.UserRepository;
import com.devflow.user.UserResponse;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Notifications are created by the other services when someone is mentioned,
 * a ticket discussion gets a reply or a task is assigned. Each user only sees
 * their own.
 */
@Service
public class NotificationService {

    private final NotificationRepository notifications;
    private final UserRepository users;
    private final CurrentUser currentUser;
    private final TimeSource time;
    private final LiveUpdates live;
    private final ProjectRepository projects;
    private final ProjectService projectService;
    private final com.devflow.settings.NotificationPreferencesRepository preferences;
    private final RoleGrantsStore grants;
    private final TaskRepository tasks;

    public NotificationService(NotificationRepository notifications, UserRepository users, CurrentUser currentUser,
            TimeSource time, LiveUpdates live, ProjectRepository projects, ProjectService projectService,
            com.devflow.settings.NotificationPreferencesRepository preferences, RoleGrantsStore grants,
            TaskRepository tasks) {
        this.preferences = preferences;
        this.grants = grants;
        this.tasks = tasks;
        this.notifications = notifications;
        this.users = users;
        this.currentUser = currentUser;
        this.time = time;
        this.live = live;
        this.projects = projects;
        this.projectService = projectService;
    }

    /**
     * Notifies {@code recipientId} about something the signed-in user did, in the
     * caller's transaction. Nobody is notified about their own actions.
     * Returns true if a notification was created.
     */
    public boolean notify(String recipientId, String type, String projectId, String message, String target,
            String excerpt, NotificationSubject subject) {
        if (recipientId == null || recipientId.equals(currentUser.id()) || !canSee(recipientId, projectId, type, target)) {
            return false;
        }
        // Settings > Notifications: they turned this kind off.
        if (!preferences.findById(recipientId).map(found -> found.wants(type)).orElse(true)) {
            return false;
        }
        Notification notification = notifications.save(new Notification(Ids.newId("n"), recipientId, type,
                projectId, currentUser.id(), message, target, Objects.requireNonNullElse(excerpt, ""), subject,
                time.now()));
        live.notificationCreated(NotificationResponse.from(notification, UserResponse.publicProfile(currentUser.user())));
        return true;
    }

    /**
     * Notifies {@code recipientId} about something DevFlow does by itself (a meeting reminder): there
     * may be no signed-in user, and {@code actorId} (who scheduled the meeting) is notified as well.
     * The same checks otherwise: they see the project and its module, and want this kind.
     */
    @Transactional
    public boolean notifyFromSystem(String recipientId, String type, String projectId, String actorId, String message,
            String target, String excerpt, NotificationSubject subject) {
        if (recipientId == null || !canSee(recipientId, projectId, type, target)) {
            return false;
        }
        if (!preferences.findById(recipientId).map(found -> found.wants(type)).orElse(true)) {
            return false;
        }
        Notification notification = notifications.save(new Notification(Ids.newId("n"), recipientId, type,
                projectId, actorId, message, target, Objects.requireNonNullElse(excerpt, ""), subject, time.now()));
        UserResponse actor = users.findById(actorId).map(UserResponse::publicProfile).orElse(null);
        live.notificationCreated(NotificationResponse.from(notification, actor));
        return true;
    }

    /**
     * The module a notification of this type is about, as its view key: mentions and discussion
     * replies belong to Team Chat, bug updates to Issues & Bugs, failed tests to the QA Center,
     * deployments to Releases, the rest to the project itself.
     */
    static ProjectPermission viewFor(String type) {
        return switch (type) {
            case "mention", "discussion" -> ProjectPermission.VIEW_CHAT;
            case "bug_status" -> ProjectPermission.VIEW_BUGS;
            case "test_failed" -> ProjectPermission.VIEW_QA;
            case "deploy" -> ProjectPermission.VIEW_RELEASES;
            case "meeting_invite", "meeting_reminder", "meeting_work", "meeting_action", "meeting_file",
                    "meeting_minutes", "meeting_followup" ->
                    ProjectPermission.VIEW_MEETINGS;
            default -> ProjectPermission.VIEW;
        };
    }

    /**
     * Someone who can't see the project (off it, not an admin), or the module it is about, isn't
     * told about it: see ProjectPermissions.
     */
    private boolean canSee(String userId, String projectId, String type, String target) {
        User recipient = users.findById(userId).orElse(null);
        Project project = projects.findById(projectId).orElse(null);
        if (recipient == null || project == null) {
            return false;
        }
        ProjectPermissions.Result access = ProjectPermissions.calculate(grants.current(), recipient.getRole(),
                project.membershipOf(userId));
        return access.has(viewFor(type)) && (!isAboutABug(target) || access.has(ProjectPermission.VIEW_BUGS));
    }

    /** The target is a bug's key (a bug's discussion, a mention there, a bug assigned). */
    private boolean isAboutABug(String target) {
        return target != null && !target.isEmpty() && tasks.findByKeyIn(List.of(target)).stream()
                .anyMatch(task -> TaskMeta.BUG.equals(task.getType()));
    }

    /** Reading a conversation also reads your notifications about its messages. */
    public void markConversationRead(String conversationType, String conversationId) {
        notifications.markConversationRead(currentUser.id(), conversationType, conversationId);
    }

    /**
     * The signed-in user's notifications, newest first, for the projects and modules they can still
     * see (after someone is taken off a project, or loses a module, its notifications stay stored
     * but aren't shown).
     */
    @Transactional(readOnly = true)
    public List<NotificationResponse> listMine() {
        Map<String, Set<ProjectPermission>> permissions = projectService.myPermissionSets();
        List<Notification> visible = notifications.findByUserIdOrderByCreatedAtDesc(currentUser.id()).stream()
                .filter(notification -> permissions.getOrDefault(notification.getProjectId(), Set.of())
                        .contains(viewFor(notification.getType())))
                .toList();
        // About a bug: only with Issues & Bugs in its project.
        Set<String> bugKeys = tasks.findByKeyIn(visible.stream().map(Notification::getTarget)
                        .filter(Objects::nonNull).distinct().toList()).stream()
                .filter(task -> TaskMeta.BUG.equals(task.getType()))
                .map(Task::getKey)
                .collect(java.util.stream.Collectors.toSet());
        List<Notification> mine = visible.stream()
                .filter(notification -> !bugKeys.contains(notification.getTarget()) || permissions
                        .getOrDefault(notification.getProjectId(), Set.of()).contains(ProjectPermission.VIEW_BUGS))
                .toList();
        Map<String, User> actors = users.findAllByIdAsMap(mine.stream().map(Notification::getActorId).toList());
        return mine.stream()
                .map(notification -> {
                    User actor = actors.get(notification.getActorId());
                    return NotificationResponse.from(notification, actor == null ? null : UserResponse.publicProfile(actor));
                })
                .toList();
    }

    /** Marks the signed-in user's notifications with these ids as read. Returns the ids that changed. */
    @Transactional
    public List<String> markRead(List<String> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        List<String> changed = notifications.findUnreadIds(currentUser.id(), ids);
        if (!changed.isEmpty()) {
            notifications.markRead(changed);
            live.notificationsRead(currentUser.id(), changed);
        }
        return changed;
    }
}
