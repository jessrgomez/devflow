package com.devflow.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Rendered as "<actor> <message> <target>", e.g. "Priya mentioned you in #general".
 * Types: mention, discussion, assigned, review_requested, test_failed, deploy.
 */
@Entity
@Table(name = "notifications")
public class Notification {

    @Id
    private String id;

    /** The recipient. */
    @Column(name = "user_id")
    private String userId;

    private String type;

    @Column(name = "project_id")
    private String projectId;

    @Column(name = "actor_id")
    private String actorId;

    private String message;

    private String target;

    private String excerpt;

    /** Null when the notification opens nothing (e.g. a deploy). */
    @Embedded
    private NotificationSubject subject;

    @Column(name = "is_read")
    private boolean read;

    @Column(name = "created_at")
    private Instant createdAt;

    protected Notification() {
    }

    Notification(String id, String userId, String type, String projectId, String actorId, String message,
            String target, String excerpt, NotificationSubject subject, Instant createdAt) {
        this.id = id;
        this.userId = userId;
        this.type = type;
        this.projectId = projectId;
        this.actorId = actorId;
        this.message = message;
        this.target = target;
        this.excerpt = excerpt;
        this.subject = subject;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getUserId() {
        return userId;
    }

    public String getType() {
        return type;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getActorId() {
        return actorId;
    }

    public String getMessage() {
        return message;
    }

    public String getTarget() {
        return target;
    }

    public String getExcerpt() {
        return excerpt;
    }

    public NotificationSubject getSubject() {
        return subject;
    }

    public boolean isRead() {
        return read;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
