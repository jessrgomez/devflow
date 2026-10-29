package com.devflow.release;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;

/**
 * A version of one project (2.14.0) that tasks are planned into. It is
 * "released" once a successful production deployment of it is recorded.
 */
@Entity
@Table(name = "releases")
public class Release {

    public static final String PLANNED = "planned";
    public static final String RELEASED = "released";

    @Id
    private String id;

    @Column(name = "project_id")
    private String projectId;

    private String version;

    private String name;

    private String description;

    @Column(name = "target_date")
    private LocalDate targetDate;

    private String status;

    @Column(name = "released_at")
    private Instant releasedAt;

    @Column(name = "released_by_id")
    private String releasedById;

    @Column(name = "created_by_id")
    private String createdById;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    protected Release() {
    }

    Release(String id, String projectId, String createdById, Instant createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.status = PLANNED;
        this.createdById = createdById;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    void apply(ReleaseValidator.Values values, Instant now) {
        version = values.version();
        name = values.name();
        description = values.description();
        targetDate = values.targetDate() == null ? null : LocalDate.parse(values.targetDate());
        updatedAt = now;
    }

    /** A successful production deployment ships it (once; later deployments don't change the date). */
    void markReleased(String userId, Instant now) {
        if (isReleased()) {
            return;
        }
        status = RELEASED;
        releasedAt = now;
        releasedById = userId;
        updatedAt = now;
    }

    public boolean isReleased() {
        return RELEASED.equals(status);
    }

    /** "v2.14.0" for the activity feed (unless the version already starts with a v). */
    public String label() {
        return version.matches("(?i)v\\d.*") ? version : "v" + version;
    }

    public String getId() {
        return id;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getVersion() {
        return version;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public LocalDate getTargetDate() {
        return targetDate;
    }

    public String getStatus() {
        return status;
    }

    public Instant getReleasedAt() {
        return releasedAt;
    }

    public String getReleasedById() {
        return releasedById;
    }

    public String getCreatedById() {
        return createdById;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
