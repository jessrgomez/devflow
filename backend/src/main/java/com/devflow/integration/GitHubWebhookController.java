package com.devflow.integration;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * GitHub calls this for pushes and pull requests (Settings > Webhooks in the
 * repository: payload URL https://your-server/api/integrations/github, content
 * type application/json, the DEVFLOW_GITHUB_WEBHOOK_SECRET as secret). No session:
 * the signature is the authentication (see GitHubWebhookService).
 */
@RestController
public class GitHubWebhookController {

    private final GitHubWebhookService webhooks;

    public GitHubWebhookController(GitHubWebhookService webhooks) {
        this.webhooks = webhooks;
    }

    /** The raw body, because the signature is computed over the exact bytes GitHub sent. */
    @PostMapping(path = "/api/integrations/github", consumes = MediaType.APPLICATION_JSON_VALUE)
    public GitHubWebhookService.Result receive(@RequestHeader(name = "X-GitHub-Event", defaultValue = "") String event,
            @RequestHeader(name = "X-Hub-Signature-256", required = false) String signature,
            @RequestBody byte[] body) {
        return webhooks.receive(event, signature, body);
    }
}
