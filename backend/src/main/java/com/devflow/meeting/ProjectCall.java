package com.devflow.meeting;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * A call someone started on the project's call link (project_calls). DevFlow knows who started it
 * and when, not who joined or whether it is still going.
 */
@Entity
@Table(name = "project_calls")
public class ProjectCall {

    @Id
    private String id;

    @Column(name = "project_id")
    private String projectId;

    @Column(name = "started_by")
    private String startedBy;

    private String url;

    @Column(name = "started_at")
    private Instant startedAt;

    protected ProjectCall() {
    }

    ProjectCall(String id, String projectId, String startedBy, String url, Instant startedAt) {
        this.id = id;
        this.projectId = projectId;
        this.startedBy = startedBy;
        this.url = url;
        this.startedAt = startedAt;
    }

    public String getId() {
        return id;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getStartedBy() {
        return startedBy;
    }

    public String getUrl() {
        return url;
    }

    public Instant getStartedAt() {
        return startedAt;
    }
}
