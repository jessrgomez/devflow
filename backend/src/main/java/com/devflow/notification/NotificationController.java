package com.devflow.notification;

import com.devflow.common.ValidationException;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** notificationService.js */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    /** PATCH body: { ids, read: true }. Only marking as read is supported. */
    public record MarkReadRequest(List<String> ids, Boolean read) {
    }

    public record MarkReadResponse(List<String> ids) {
    }

    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    public List<NotificationResponse> list() {
        return notifications.listMine();
    }

    @PatchMapping
    public MarkReadResponse markRead(@RequestBody MarkReadRequest request) {
        if (!Boolean.TRUE.equals(request.read())) {
            throw ValidationException.of("read", "Notifications can only be marked as read.");
        }
        if (request.ids() == null) {
            throw ValidationException.of("ids", "Send the ids of the notifications to mark as read.");
        }
        return new MarkReadResponse(notifications.markRead(request.ids()));
    }
}
