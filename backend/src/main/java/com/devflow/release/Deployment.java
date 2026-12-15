package com.devflow.release;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** A release deployed to an environment, recorded by hand (Releases page) or by CI. */
@Entity
@Table(name = "deployments")
public class Deployment {

    /** The environments, in the order a release moves through them (Delivery shows them in this order). */
    public static final String DEVELOPMENT = "development";
    public static final String STAGING = "staging";
    public static final String UAT = "uat";
    public static final String PRODUCTION = "production";
    public static final String SUCCEEDED = "succeeded";
    public static final String FAILED = "failed";
    public static final String SOURCE_MANUAL = "manual";
    public static final String SOURCE_CI = "ci";

    @Id
    private String id;

    @Column(name = "release_id")
    private String releaseId;

    @Column(name = "project_id")
    private String projectId;

    private String environment;

    private String status;

    private String source;

    @Column(name = "commit_sha")
    private String commitSha;

    private String url;

    private String notes;

    /** Null when CI recorded it. */
    @Column(name = "deployed_by_id")
    private String deployedById;

    @Column(name = "deployed_at")
    private Instant deployedAt;

    protected Deployment() {
    }

    Deployment(String id, Release release, DeploymentValidator.Values values, String source, String deployedById,
            Instant deployedAt) {
        this.id = id;
        this.releaseId = release.getId();
        this.projectId = release.getProjectId();
        this.environment = values.environment();
        this.status = values.status();
        this.source = source;
        this.commitSha = values.commitSha();
        this.url = values.url();
        this.notes = values.notes();
        this.deployedById = deployedById;
        this.deployedAt = deployedAt;
    }

    /** Whether this deployment ships its release. */
    boolean shipsRelease() {
        return PRODUCTION.equals(environment) && SUCCEEDED.equals(status);
    }

    public String getId() {
        return id;
    }

    public String getReleaseId() {
        return releaseId;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getEnvironment() {
        return environment;
    }

    public String getStatus() {
        return status;
    }

    public String getSource() {
        return source;
    }

    public String getCommitSha() {
        return commitSha;
    }

    public String getUrl() {
        return url;
    }

    public String getNotes() {
        return notes;
    }

    public String getDeployedById() {
        return deployedById;
    }

    public Instant getDeployedAt() {
        return deployedAt;
    }
}
