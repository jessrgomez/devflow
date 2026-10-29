package com.devflow.integration;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * A commit or pull request that mentions a task key (WEB-142), reported by the
 * GitHub webhook. One row per task it mentions; a pull request's row is updated
 * as it changes (open, merged, closed).
 */
@Entity
@Table(name = "git_links")
public class GitLink {

    public static final String COMMIT = "commit";
    public static final String PULL_REQUEST = "pull_request";

    @Id
    private String id;

    @Column(name = "task_id")
    private String taskId;

    @Column(name = "project_id")
    private String projectId;

    private String kind;

    /** owner/name, e.g. acme/customer-portal. */
    private String repository;

    /** The commit SHA, or the pull request number. */
    @Column(name = "external_id")
    private String externalId;

    private String title;

    private String url;

    private String author;

    /** Pull requests only: open | merged | closed. */
    private String state;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    protected GitLink() {
    }

    GitLink(String id, String taskId, String projectId, String kind, String repository, String externalId,
            Instant createdAt) {
        this.id = id;
        this.taskId = taskId;
        this.projectId = projectId;
        this.kind = kind;
        this.repository = repository;
        this.externalId = externalId;
        this.createdAt = createdAt;
    }

    void update(String title, String url, String author, String state, Instant now) {
        this.title = title;
        this.url = url;
        this.author = author;
        this.state = state;
        this.updatedAt = now;
    }

    public String getId() {
        return id;
    }

    public String getTaskId() {
        return taskId;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getKind() {
        return kind;
    }

    public String getRepository() {
        return repository;
    }

    public String getExternalId() {
        return externalId;
    }

    public String getTitle() {
        return title;
    }

    public String getUrl() {
        return url;
    }

    public String getAuthor() {
        return author;
    }

    public String getState() {
        return state;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
