package com.devflow.notification;

import com.devflow.common.CurrentUser;
import com.devflow.common.Ids;
import com.devflow.common.TimeSource;
import com.devflow.live.LiveUpdates;
import com.devflow.user.User;
import com.devflow.user.UserRepository;
import com.devflow.user.UserResponse;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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

    public NotificationService(NotificationRepository notifications, UserRepository users, CurrentUser currentUser,
            TimeSource time, LiveUpdates live) {
        this.notifications = notifications;
        this.users = users;
        this.currentUser = currentUser;
        this.time = time;
        this.live = live;
    }

    /**
     * Notifies {@code recipientId} about something the signed-in user did, in the
     * caller's transaction. Nobody is notified about their own actions.
     * Returns true if a notification was created.
     */
    public boolean notify(String recipientId, String type, String projectId, String message, String target,
            String excerpt, NotificationSubject subject) {
        if (recipientId == null || recipientId.equals(currentUser.id())) {
            return false;
        }
        Notification notification = notifications.save(new Notification(Ids.newId("n"), recipientId, type,
                projectId, currentUser.id(), message, target, Objects.requireNonNullElse(excerpt, ""), subject,
                time.now()));
        live.notificationCreated(NotificationResponse.from(notification, UserResponse.from(currentUser.user())));
        return true;
    }

    /** Reading a conversation also reads your notifications about its messages. */
    public void markConversationRead(String conversationType, String conversationId) {
        notifications.markConversationRead(currentUser.id(), conversationType, conversationId);
    }

    /** The signed-in user's notifications, newest first. */
    @Transactional(readOnly = true)
    public List<NotificationResponse> listMine() {
        List<Notification> mine = notifications.findByUserIdOrderByCreatedAtDesc(currentUser.id());
        Map<String, User> actors = users.findAllByIdAsMap(mine.stream().map(Notification::getActorId).toList());
        return mine.stream()
                .map(notification -> {
                    User actor = actors.get(notification.getActorId());
                    return NotificationResponse.from(notification, actor == null ? null : UserResponse.from(actor));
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
