package com.devflow.activity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * One line in a project's activity feed: "<actor> <action> <target> <detail>",
 * with an optional quoted excerpt. Types: status_change, comment, test_failed,
 * test_passed, test_blocked, deploy, created, assigned, completed, updated.
 * The actor is null for what CI or an integration did. meetingId: the meeting an entry is about
 * (its history, MeetingHistoryService), else null.
 */
@Entity
@Table(name = "activity")
public class Activity {

    @Id
    private String id;

    @Column(name = "project_id")
    private String projectId;

    private String type;

    @Column(name = "actor_id")
    private String actorId;

    private String action;

    private String target;

    private String detail;

    private String excerpt;

    @Column(name = "meeting_id")
    private String meetingId;

    @Column(name = "created_at")
    private Instant createdAt;

    protected Activity() {
    }

    Activity(String id, String projectId, String type, String actorId, String action, String target, String detail,
            String excerpt, Instant createdAt) {
        this(id, projectId, type, actorId, action, target, detail, excerpt, null, createdAt);
    }

    Activity(String id, String projectId, String type, String actorId, String action, String target, String detail,
            String excerpt, String meetingId, Instant createdAt) {
        this.meetingId = meetingId;
        this.id = id;
        this.projectId = projectId;
        this.type = type;
        this.actorId = actorId;
        this.action = action;
        this.target = target;
        this.detail = detail;
        this.excerpt = excerpt;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getType() {
        return type;
    }

    public String getActorId() {
        return actorId;
    }

    public String getAction() {
        return action;
    }

    public String getTarget() {
        return target;
    }

    public String getDetail() {
        return detail;
    }

    public String getExcerpt() {
        return excerpt;
    }

    public String getMeetingId() {
        return meetingId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
