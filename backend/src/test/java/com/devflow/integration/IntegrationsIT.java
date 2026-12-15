package com.devflow.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * The GitHub webhook and CI deployment reports, called the way GitHub and CI do:
 * no session and no CSRF token, only the signature or the token
 * (the secrets are in application-it.yml).
 */
class IntegrationsIT extends ApiIntegrationTest {

    private static final String SECRET = "it-github-webhook-secret-0123456789";
    private static final String DEPLOY_TOKEN = "it-deploy-token-0123456789abcdef";

    @Test
    void refusesWebhooksWithoutTheRightSignature() throws Exception {
        String body = push("WEB-150 add the modal");
        mvc.perform(post("/api/integrations/github").header("X-GitHub-Event", "push")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/integrations/github").header("X-GitHub-Event", "push")
                        .header("X-Hub-Signature-256", sign("another-secret-0123456789", body))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        assertThat(count("SELECT COUNT(*) FROM git_links WHERE task_id = 't-150'")).isZero();

        github("ping", "{\"zen\": \"Keep it logically awesome.\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.linked").value(0));
    }

    @Test
    void linksCommitsToTheTasksTheyMention() throws Exception {
        String body = push("WEB-150 session timeout modal\n\nAlso touches web-149 and UTF-8 handling. ZZZ-1 is unknown.");
        github("push", body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.linked").value(2));
        github("push", body).andExpect(jsonPath("$.linked").value(2)); // a redelivery doesn't duplicate
        assertThat(count("SELECT COUNT(*) FROM git_links WHERE external_id = 'abc1234def5678abc1234def5678abc1234def56'"))
                .isEqualTo(2);

        getJson("/api/tasks/t-150/git-links")
                .andExpect(jsonPath("$[0].kind").value("commit"))
                .andExpect(jsonPath("$[0].title").value("WEB-150 session timeout modal"))
                .andExpect(jsonPath("$[0].repository").value("acme/customer-portal"))
                .andExpect(jsonPath("$[0].author").value("alex-rivera"))
                .andExpect(jsonPath("$[0].state").doesNotExist());
        getJson("/api/projects/p-web/git-links")
                .andExpect(jsonPath("$[?(@.taskId == 't-149')].kind", contains("commit")));
    }

    @Test
    void tracksAPullRequestThroughItsLife() throws Exception {
        github("pull_request", pullRequest("opened", false, "open"))
                .andExpect(jsonPath("$.linked").value(1));
        getJson("/api/tasks/t-149/git-links")
                .andExpect(jsonPath("$[?(@.kind == 'pull_request')].state", contains("open")))
                .andExpect(jsonPath("$[?(@.kind == 'pull_request')].externalId", contains("418")));

        github("pull_request", pullRequest("closed", true, "closed"));
        getJson("/api/tasks/t-149/git-links")
                .andExpect(jsonPath("$[?(@.kind == 'pull_request')].state", contains("merged")));
        assertThat(count("SELECT COUNT(*) FROM git_links WHERE task_id = 't-149' AND kind = 'pull_request'"))
                .isEqualTo(1);
    }

    @Test
    void ciReportsDeploymentsWithTheDeployToken() throws Exception {
        String body = """
                {"project": "web", "version": "v2.13.0", "environment": "production",
                 "commitSha": "b3c4d5e6f7a8b9c0d1e2f3a4b5c6d7e8f9a0b1c2", "url": "https://portal.devflow.example"}""";
        mvc.perform(post("/api/integrations/deployments").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/integrations/deployments").header("Authorization", "Bearer wrong-token-0123456789")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());

        deploy(body)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.source").value("ci"))
                .andExpect(jsonPath("$.releaseId").value("rel-web-2-13"))
                .andExpect(jsonPath("$.deployedById").doesNotExist());
        assertThat(count("SELECT COUNT(*) FROM releases WHERE id = 'rel-web-2-13' AND status = 'released'"))
                .isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM activity WHERE action = 'released' AND actor_id IS NULL"))
                .isEqualTo(1);

        deploy("""
                {"project": "WEB", "version": "3.0.0", "environment": "staging"}""")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("WEB has no release 3.0.0. Create it on the Releases page first."));
        deploy("""
                {"project": "WEB", "version": "2.14.0", "environment": "qa"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.environment").value("Choose development, staging, uat or production."));
    }

    @Test
    void findsTaskKeysOnlyAsWholeWords() {
        assertThat(GitHubWebhookService.taskKeys("Fix WEB-142, refs pay-63; feature/web-150-modal"))
                .containsExactly("WEB-142", "PAY-63", "WEB-150");
        assertThat(GitHubWebhookService.taskKeys("MYWEBSITE-142 WEB-1420a WEB-0 ISO-8601x")).isEmpty();
    }

    private ResultActions github(String event, String body) throws Exception {
        return mvc.perform(post("/api/integrations/github").header("X-GitHub-Event", event)
                .header("X-Hub-Signature-256", sign(SECRET, body))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions deploy(String body) throws Exception {
        return mvc.perform(post("/api/integrations/deployments").header("Authorization", "Bearer " + DEPLOY_TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String sign(String secret, String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    }

    private static String push(String message) {
        return """
                {"ref": "refs/heads/main", "repository": {"full_name": "acme/customer-portal"},
                 "commits": [{"id": "abc1234def5678abc1234def5678abc1234def56", "message": %s,
                   "url": "https://github.com/acme/customer-portal/commit/abc1234def5678abc1234def5678abc1234def56",
                   "timestamp": "2026-10-29T10:00:00+08:00",
                   "author": {"name": "Alex Rivera", "username": "alex-rivera"}}]}"""
                .formatted("\"" + message.replace("\n", "\\n") + "\"");
    }

    private static String pullRequest(String action, boolean merged, String state) {
        return """
                {"action": "%s", "repository": {"full_name": "acme/customer-portal"},
                 "pull_request": {"number": 418, "title": "Notification preferences screen", "body": "",
                   "html_url": "https://github.com/acme/customer-portal/pull/418", "state": "%s", "merged": %s,
                   "created_at": "2026-10-29T02:00:00Z", "user": {"login": "daniel-okafor"},
                   "head": {"ref": "feature/web-149-preferences"}}}"""
                .formatted(action, state, merged);
    }
}
