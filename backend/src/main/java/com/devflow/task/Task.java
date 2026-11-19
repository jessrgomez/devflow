package com.devflow.task;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "tasks")
public class Task {

    @Id
    private String id;

    @Column(name = "project_id")
    private String projectId;

    /** 142 in WEB-142. */
    @Column(name = "task_number")
    private int number;

    @Column(name = "task_key")
    private String key;

    @Column(name = "sprint_id")
    private String sprintId;

    /** The release this task ships in, or null. */
    @Column(name = "release_id")
    private String releaseId;

    private String title;

    private String description;

    private String type;

    private String status;

    private String priority;

    @Column(name = "assignee_id")
    private String assigneeId;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(name = "story_points")
    private Integer storyPoints;

    @Column(name = "reporter_id")
    private String reporterId;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    /**
     * Goes up by one with every saved change (null until the task is first saved). Clients send it back
     * as If-Match so a change made from an outdated copy is refused instead of overwriting another one.
     */
    @Version
    private Long version;

    protected Task() {
    }

    Task(String id, String projectId, int number, String key, String reporterId, Instant createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.number = number;
        this.key = key;
        this.reporterId = reporterId;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    /** Copies the editable fields (the same ones as the task form). */
    void apply(TaskValidator.Values values, Instant now) {
        title = values.title();
        description = values.description();
        type = values.type();
        status = values.status();
        priority = values.priority();
        assigneeId = values.assigneeId();
        dueDate = values.dueDate() == null ? null : LocalDate.parse(values.dueDate());
        storyPoints = values.storyPoints();
        changedAt(now);
    }

    /** Changed now, without a field of its own changing (the next version). */
    void touch(Instant now) {
        changedAt(now);
    }

    void setReleaseId(String releaseId, Instant now) {
        this.releaseId = releaseId;
        changedAt(now);
    }

    /**
     * Every saved change gets a later updatedAt, even in the same millisecond as the last one, so the
     * task is always written and its version always goes up by one (a bug's step or files may leave
     * every other field as it was). A new task keeps updatedAt = createdAt.
     */
    private void changedAt(Instant now) {
        updatedAt = version != null && !now.isAfter(updatedAt) ? updatedAt.plusMillis(1) : now;
    }

    public String getId() {
        return id;
    }

    public String getProjectId() {
        return projectId;
    }

    public int getNumber() {
        return number;
    }

    public String getKey() {
        return key;
    }

    public String getSprintId() {
        return sprintId;
    }

    public String getReleaseId() {
        return releaseId;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public String getType() {
        return type;
    }

    public String getStatus() {
        return status;
    }

    public String getPriority() {
        return priority;
    }

    public String getAssigneeId() {
        return assigneeId;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public Integer getStoryPoints() {
        return storyPoints;
    }

    public String getReporterId() {
        return reporterId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Long getVersion() {
        return version;
    }
}
