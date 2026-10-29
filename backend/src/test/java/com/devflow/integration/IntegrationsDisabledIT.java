package com.devflow.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

/** Without a secret or token configured, the integration endpoints don't exist. */
@TestPropertySource(properties = {"devflow.integrations.github-webhook-secret=", "devflow.integrations.deploy-token="})
class IntegrationsDisabledIT extends ApiIntegrationTest {

    @Test
    void integrationEndpointsAreOffWithoutSecrets() throws Exception {
        mvc.perform(post("/api/integrations/github").header("X-GitHub-Event", "ping")
                        .header("X-Hub-Signature-256", "sha256=00")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/integrations/deployments").header("Authorization", "Bearer anything-at-all-123456")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"project\": \"WEB\", \"version\": \"2.13.0\", \"environment\": \"staging\"}"))
                .andExpect(status().isNotFound());
    }
}
