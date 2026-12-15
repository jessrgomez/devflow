package com.devflow.release;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.Test;

class ReleasesIT extends ApiIntegrationTest {

    @Test
    void managersCreateAndEditReleases() throws Exception {
        actAs(MANAGER);
        postJson("/api/projects/p-web/releases", """
                {"version": " 2.15.0 ", "name": " Exports ", "description": "", "targetDate": "2026-12-01"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.version").value("2.15.0"))
                .andExpect(jsonPath("$.name").value("Exports"))
                .andExpect(jsonPath("$.status").value("planned"))
                .andExpect(jsonPath("$.targetDate").value("2026-12-01"))
                .andExpect(jsonPath("$.createdById").value(MANAGER));

        getJson("/api/projects/p-web/releases")
                .andExpect(jsonPath("$[0].version").value("2.15.0"))
                .andExpect(jsonPath("$.length()").value(4));
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("created release"))
                .andExpect(jsonPath("$[0].target").value("v2.15.0"));

        patchJson("/api/releases/rel-web-2-14", """
                {"name": "Invoices", "targetDate": null}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Invoices"))
                .andExpect(jsonPath("$.version").value("2.14.0"))
                .andExpect(jsonPath("$.targetDate").doesNotExist());
    }

    @Test
    void rejectsInvalidReleasesWithTheFormsMessages() throws Exception {
        actAs(MANAGER);
        postJson("/api/projects/p-web/releases", """
                {"version": "v2.13.0", "name": "", "description": "", "targetDate": "soon"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.version").value("This project already has a release v2.13.0."))
                .andExpect(jsonPath("$.errors.targetDate").value("Enter a valid date."));
        postJson("/api/projects/p-web/releases", """
                {"version": "2.15 final", "name": "", "description": ""}""")
                .andExpect(jsonPath("$.errors.version").value("Use letters, digits, dots and dashes, like 2.14.0."));
        // The same version is fine in another project (one of Sofia's).
        postJson("/api/projects/p-fld/releases", """
                {"version": "2.13.0", "name": "", "description": ""}""")
                .andExpect(status().isCreated());
    }

    @Test
    void onlyManagersAndAdminsManageReleases() throws Exception {
        actAs(MEMBER);
        postJson("/api/projects/p-web/releases", """
                {"version": "9.9.9", "name": "", "description": ""}""")
                .andExpect(status().isForbidden());
        postJson("/api/releases/rel-web-2-13/deployments", """
                {"environment": "production"}""")
                .andExpect(status().isForbidden());
        getJson("/api/projects/p-web/releases").andExpect(status().isOk()); // everyone can read them
    }

    @Test
    void tasksMoveBetweenPlannedReleasesOfTheirProject() throws Exception {
        patchJson("/api/tasks/t-150", """
                {"releaseId": "rel-web-2-13"}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.releaseId").value("rel-web-2-13"));
        patchJson("/api/tasks/t-150", """
                {"releaseId": null}""")
                .andExpect(jsonPath("$.releaseId").doesNotExist());

        patchJson("/api/tasks/t-150", """
                {"releaseId": "rel-web-2-12"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.releaseId").value("Release 2.12.0 has shipped. Choose a planned release."));
        patchJson("/api/tasks/t-150", """
                {"releaseId": "rel-pay-1-8-2"}""")
                .andExpect(jsonPath("$.errors.releaseId").value("Choose a release of this project."));
        patchJson("/api/tasks/t-127", """
                {"releaseId": "rel-web-2-14"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.releaseId").value("WEB-127 shipped in a release, so it stays in it."));
        // Other edits of a shipped task still work.
        patchJson("/api/tasks/t-127", """
                {"priority": "low"}""")
                .andExpect(status().isOk());
    }

    @Test
    void aSuccessfulProductionDeploymentShipsTheRelease() throws Exception {
        actAs(MANAGER);
        postJson("/api/releases/rel-web-2-13/deployments", """
                {"environment": "staging", "status": "failed", "notes": "Smoke test failed"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.source").value("manual"));
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("deployed"))
                .andExpect(jsonPath("$[0].detail").value("to staging, which failed"));
        assertThat(count("SELECT COUNT(*) FROM releases WHERE id = 'rel-web-2-13' AND status = 'released'")).isZero();

        postJson("/api/releases/rel-web-2-13/deployments", """
                {"environment": "production", "commitSha": "B3C4D5E", "url": "https://portal.devflow.example"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("succeeded"))
                .andExpect(jsonPath("$.commitSha").value("b3c4d5e"))
                .andExpect(jsonPath("$.deployedById").value(MANAGER));

        getJson("/api/projects/p-web/releases")
                .andExpect(jsonPath("$[?(@.id == 'rel-web-2-13')].status", contains("released")))
                .andExpect(jsonPath("$[?(@.id == 'rel-web-2-13')].releasedById", contains(MANAGER)))
                .andExpect(jsonPath("$[?(@.id == 'rel-web-2-13')].releasedAt", contains(notNullValue())));
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].type").value("deploy"))
                .andExpect(jsonPath("$[0].action").value("released"))
                .andExpect(jsonPath("$[0].target").value("v2.13.0"))
                .andExpect(jsonPath("$[0].actorId").value(MANAGER));
        getJson("/api/projects/p-web/deployments")
                .andExpect(jsonPath("$[0].environment").value("production"))
                .andExpect(jsonPath("$[1].status").value("failed"));
    }

    @Test
    void rejectsInvalidDeployments() throws Exception {
        actAs(ADMIN);
        postJson("/api/releases/rel-web-2-13/deployments", """
                {"environment": "qa", "status": "maybe", "commitSha": "not-a-sha", "url": "ftp://x"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.environment").value("Choose development, staging, uat or production."))
                .andExpect(jsonPath("$.errors.status").value("Choose whether the deployment succeeded or failed."))
                .andExpect(jsonPath("$.errors.commitSha").value("Enter a commit SHA: 7 to 40 letters a–f and digits."))
                .andExpect(jsonPath("$.errors.url").value("Enter a full link, starting with https://"));
        postJson("/api/releases/rel-nope/deployments", """
                {"environment": "staging"}""")
                .andExpect(status().isNotFound());
    }
}
