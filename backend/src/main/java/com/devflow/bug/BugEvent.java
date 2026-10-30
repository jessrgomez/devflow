package com.devflow.bug;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** One line of a bug's history (bug_events). Never changed or removed once written. */
@Entity
@Table(name = "bug_events")
public class BugEvent {

    static final String CREATED = "created";
    static final String UPDATED = "updated";
    static final String TRANSITION = "transition";
    static final String ATTACHMENT = "attachment";

    @Id
    private String id;

    @Column(name = "task_id")
    private String taskId;

    @Column(name = "actor_id")
    private String actorId;

    private String type;

    @Column(name = "from_status")
    private String fromStatus;

    @Column(name = "to_status")
    private String toStatus;

    private String summary;

    private String note;

    @Column(name = "created_at")
    private Instant createdAt;

    protected BugEvent() {
    }

    BugEvent(String id, String taskId, String actorId, String type, String fromStatus, String toStatus,
            String summary, String note, Instant createdAt) {
        this.id = id;
        this.taskId = taskId;
        this.actorId = actorId;
        this.type = type;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.summary = summary;
        this.note = note;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getTaskId() {
        return taskId;
    }

    public String getActorId() {
        return actorId;
    }

    public String getType() {
        return type;
    }

    public String getFromStatus() {
        return fromStatus;
    }

    public String getToStatus() {
        return toStatus;
    }

    public String getSummary() {
        return summary;
    }

    public String getNote() {
        return note;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
