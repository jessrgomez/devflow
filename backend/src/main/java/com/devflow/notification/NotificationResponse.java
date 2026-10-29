package com.devflow.notification;

import com.devflow.user.UserResponse;
import java.time.Instant;

/** A notification with its actor embedded, so the menu needs no second lookup. */
public record NotificationResponse(String id, String userId, String type, String projectId, String actorId,
        String message, String target, String excerpt, NotificationSubject subject, Instant createdAt, boolean read,
        UserResponse actor) {

    static NotificationResponse from(Notification notification, UserResponse actor) {
        return new NotificationResponse(notification.getId(), notification.getUserId(), notification.getType(),
                notification.getProjectId(), notification.getActorId(), notification.getMessage(),
                notification.getTarget(), notification.getExcerpt(), notification.getSubject(),
                notification.getCreatedAt(), notification.isRead(), actor);
    }
}
