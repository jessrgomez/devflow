package com.devflow.release;

/**
 * A deployment to record. From the Releases page: POST /api/releases/{releaseId}/deployments.
 * From CI (DeploymentWebhookController) the release is found by project key and version.
 *   environment  staging | production
 *   status       succeeded (default) | failed
 *   commitSha, url, notes  optional
 */
public record DeploymentRequest(String environment, String status, String commitSha, String url, String notes) {
}
