package com.devflow.release;

import java.time.Instant;

/** deployedById is null when CI recorded it (source "ci"). */
public record DeploymentResponse(String id, String releaseId, String projectId, String environment, String status,
        String source, String commitSha, String url, String notes, String deployedById, Instant deployedAt) {

    public static DeploymentResponse from(Deployment deployment) {
        return new DeploymentResponse(deployment.getId(), deployment.getReleaseId(), deployment.getProjectId(),
                deployment.getEnvironment(), deployment.getStatus(), deployment.getSource(),
                deployment.getCommitSha(), deployment.getUrl(), deployment.getNotes(), deployment.getDeployedById(),
                deployment.getDeployedAt());
    }
}
