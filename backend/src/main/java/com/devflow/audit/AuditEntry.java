package com.devflow.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * One line of the audit log: who (actorId, null for the system) did what (action, e.g.
 * "account.removed") to which record (targetType + targetId), with a readable summary.
 * Entries are only ever added.
 */
@Entity
@Table(name = "audit_log")
public class AuditEntry {

    @Id
    private String id;

    @Column(name = "actor_id")
    private String actorId;

    private String action;

    @Column(name = "target_type")
    private String targetType;

    @Column(name = "target_id")
    private String targetId;

    private String summary;

    @Column(name = "created_at")
    private Instant createdAt;

    protected AuditEntry() {
    }

    AuditEntry(String id, String actorId, String action, String targetType, String targetId, String summary,
            Instant createdAt) {
        this.id = id;
        this.actorId = actorId;
        this.action = action;
        this.targetType = targetType;
        this.targetId = targetId;
        this.summary = summary;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getActorId() {
        return actorId;
    }

    public String getAction() {
        return action;
    }

    public String getTargetType() {
        return targetType;
    }

    public String getTargetId() {
        return targetId;
    }

    public String getSummary() {
        return summary;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
