package com.devflow.notification;

import com.devflow.auth.ProjectPermission;
import com.devflow.auth.ProjectPermissions;
import com.devflow.common.CurrentUser;
import com.devflow.common.Ids;
import com.devflow.common.TimeSource;
import com.devflow.live.LiveUpdates;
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

    public NotificationService(NotificationRepository notifications, UserRepository users, CurrentUser currentUser,
            TimeSource time, LiveUpdates live, ProjectRepository projects, ProjectService projectService,
            com.devflow.settings.NotificationPreferencesRepository preferences) {
        this.preferences = preferences;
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
        if (recipientId == null || recipientId.equals(currentUser.id()) || !canSee(recipientId, projectId)) {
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

    /** Someone off the project (and not an admin or manager) isn't told about it: see ProjectPermissions. */
    private boolean canSee(String userId, String projectId) {
        User recipient = users.findById(userId).orElse(null);
        return recipient != null && ProjectPermissions.of(recipient.getRole(),
                projects.findMemberIds(projectId).contains(userId), null).contains(ProjectPermission.VIEW);
    }

    /** Reading a conversation also reads your notifications about its messages. */
    public void markConversationRead(String conversationType, String conversationId) {
        notifications.markConversationRead(currentUser.id(), conversationType, conversationId);
    }

    /**
     * The signed-in user's notifications, newest first, for the projects they can still see (after
     * someone is taken off a project, its notifications stay stored but aren't shown).
     */
    @Transactional(readOnly = true)
    public List<NotificationResponse> listMine() {
        Set<String> visible = Set.copyOf(projectService.visibleProjectIds());
        List<Notification> mine = notifications.findByUserIdOrderByCreatedAtDesc(currentUser.id()).stream()
                .filter(notification -> visible.contains(notification.getProjectId()))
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
