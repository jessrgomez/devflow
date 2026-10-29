package com.devflow.integration;

import com.devflow.common.DevflowProperties;
import com.devflow.common.NotFoundException;
import com.devflow.common.UnauthorizedException;
import com.devflow.release.DeploymentRequest;
import com.devflow.release.DeploymentResponse;
import com.devflow.release.ReleaseService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * CI reports a deployment: POST /api/integrations/deployments with
 * "Authorization: Bearer $DEVFLOW_DEPLOY_TOKEN" and
 *   { project: "WEB", version: "2.14.0", environment: "production", status, commitSha, url, notes }
 * A successful production deployment ships the release. Without a token
 * configured, the endpoint doesn't exist (404).
 */
@RestController
public class DeploymentWebhookController {

    public record CiDeployment(String project, String version, String environment, String status, String commitSha,
            String url, String notes) {
    }

    private final DevflowProperties properties;
    private final ReleaseService releases;

    public DeploymentWebhookController(DevflowProperties properties, ReleaseService releases) {
        this.properties = properties;
        this.releases = releases;
    }

    @PostMapping("/api/integrations/deployments")
    @ResponseStatus(HttpStatus.CREATED)
    public DeploymentResponse record(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String auth,
            @RequestBody CiDeployment body) {
        String token = properties.integrations().deployToken();
        if (token == null) {
            throw new NotFoundException("Deployment reporting isn't set up on this server.");
        }
        if (auth == null || !auth.startsWith("Bearer ") || !sameSecret(token, auth.substring("Bearer ".length()))) {
            throw new UnauthorizedException("Send the deploy token as \"Authorization: Bearer <token>\".");
        }
        return releases.recordDeploymentFromCi(body.project(), body.version(), new DeploymentRequest(
                body.environment(), body.status(), body.commitSha(), body.url(), body.notes()));
    }

    /** Compares hashes, so the time taken doesn't depend on how much of the token was right. */
    private static boolean sameSecret(String expected, String given) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            byte[] expectedHash = sha.digest(expected.getBytes(StandardCharsets.UTF_8));
            byte[] givenHash = sha.digest(given.trim().getBytes(StandardCharsets.UTF_8));
            return MessageDigest.isEqual(expectedHash, givenHash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
