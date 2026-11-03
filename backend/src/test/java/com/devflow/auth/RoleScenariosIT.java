package com.devflow.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;

/**
 * Phase 9 regression, one person at a time, through the API (the demo people):
 *   Daniel u-5 admin, Tech Lead in WEB and PAY        Sofia u-4 manager, PM in WEB and FLD
 *   Alex u-1 Frontend Developer in WEB, PAY, FLD       Marcus u-3 Backend Developer in WEB and PAY
 *   Priya u-2 QA Engineer in WEB and PAY               Hana u-6 viewer, UI/UX Designer in WEB and FLD
 *   Leo u-7 deactivated 45 days ago (removable)        Mia u-8 deactivated 12 days ago
 */
class RoleScenariosIT extends ApiIntegrationTest {

    private static final String PRIYA = "u-2";
    private static final String MARCUS = "u-3";
    private static final String TASK = """
            {"title": "Scenario task", "type": "task", "status": "todo", "priority": "low"}""";

    private void projectRole(String projectId, String userId, String role) {
        jdbc.update("update project_members set project_role = ? where project_id = ? and user_id = ?", role, projectId,
                userId);
    }

    @Test
    void theAdminSeesEveryProjectAndManagesPeopleAndTheAuditLog() throws Exception {
        actAs(ADMIN);
        getJson("/api/projects").andExpect(jsonPath("$[*].id", containsInAnyOrder("p-web", "p-pay", "p-fld")));
        getJson("/api/projects/p-fld/tasks").andExpect(status().isOk()); // not a member of Field Service
        getJson("/api/admin/users").andExpect(status().isOk());
        getJson("/api/admin/audit-log").andExpect(status().isOk());
        getJson("/api/auth/session").andExpect(jsonPath("$.permissions", hasItem("users.manage")));
    }

    @Test
    void aManagerOnlySeesAndRunsTheProjectsTheyreOn() throws Exception {
        actAs(MANAGER); // Sofia: Customer Portal and Field Service, not Payments API
        getJson("/api/projects").andExpect(jsonPath("$[*].id", containsInAnyOrder("p-web", "p-fld")));
        getJson("/api/projects/p-pay/tasks").andExpect(status().isForbidden());
        postJson("/api/projects/p-pay/tasks", TASK).andExpect(status().isForbidden());
        getJson("/api/projects/permissions")
                .andExpect(jsonPath("$.p-pay").doesNotExist())
                .andExpect(jsonPath("$.p-web", hasItem("projects.manage_members")))
                .andExpect(jsonPath("$.p-web", hasItem("tasks.assign")))
                .andExpect(jsonPath("$.p-web", not(hasItem("tasks.review")))); // approvals need a project role
        mvc.perform(get("/api/search").param("q", "refund").with(signedIn()))
                .andExpect(jsonPath("$.results[*].projectKey", not(hasItem("PAY"))));

        // A project a manager creates is one of theirs.
        postJson("/api/projects", """
                {"name": "Mobile Wallet", "key": "WAL", "description": "", "color": "#c11574", "memberIds": ["u-1"]}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.memberIds", hasItem("u-4")));
        getJson("/api/projects/p-wal/tasks").andExpect(status().isOk());
    }

    @Test
    void aTechLeadRunsWorkOnlyWhereTheyLeadIt() throws Exception {
        projectRole("p-pay", MARCUS, "tech_lead"); // Marcus: Tech Lead in PAY, Backend Developer in WEB
        actAs(MARCUS);
        String payTask = com.jayway.jsonpath.JsonPath.read(postJson("/api/projects/p-pay/tasks", TASK)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        patchJson("/api/tasks/" + payTask, "{\"assigneeId\": \"u-2\"}").andExpect(status().isOk());
        postJson("/api/releases/rel-pay-1-8-2/deployments", "{\"environment\": \"staging\"}")
                .andExpect(status().isCreated());

        // In WEB he's a developer: no assigning others, no deployments; FLD isn't his at all.
        patchJson("/api/tasks/t-150", "{\"assigneeId\": \"u-2\"}").andExpect(status().isForbidden());
        postJson("/api/releases/rel-web-2-13/deployments", "{\"environment\": \"staging\"}")
                .andExpect(status().isForbidden());
        getJson("/api/projects/p-fld/tasks").andExpect(status().isForbidden());
        getJson("/api/projects/permissions")
                .andExpect(jsonPath("$.p-pay", hasItem("releases.deploy")))
                .andExpect(jsonPath("$.p-web", not(hasItem("releases.deploy"))))
                .andExpect(jsonPath("$.p-fld").doesNotExist());
    }

    @Test
    void aDeveloperWorksOnTheirOwnAssignments() throws Exception {
        getJson("/api/tasks?assigneeId=u-1").andExpect(jsonPath("$[*].assigneeId", everyItem(is("u-1"))));
        patchJson("/api/tasks/t-142", "{\"priority\": \"critical\"}").andExpect(status().isOk());
        patchJson("/api/tasks/t-152", "{\"assigneeId\": \"u-1\"}").andExpect(status().isOk()); // unassigned: takes it
        patchJson("/api/tasks/t-133", "{\"assigneeId\": \"u-1\"}") // Marcus's: not taken from him
                .andExpect(status().isForbidden());
        postJson("/api/releases/rel-web-2-13/deployments", "{\"environment\": \"staging\"}")
                .andExpect(status().isForbidden());
    }

    @Test
    void qaRunsTestsAndVerifiesFixes() throws Exception {
        actAs(PRIYA);
        postJson("/api/test-cases/tc-301/results", "{\"status\": \"passed\"}").andExpect(status().isCreated());
        actAs(MARCUS);
        postJson("/api/bugs/WEB-147/transitions", "{\"action\": \"submit_for_qa\", \"note\": \"Fixed.\"}")
                .andExpect(status().isOk());
        actAs(PRIYA);
        postJson("/api/bugs/WEB-147/transitions", "{\"action\": \"start_qa\"}").andExpect(status().isOk());
        postJson("/api/bugs/WEB-147/transitions", "{\"action\": \"pass_qa\", \"note\": \"Checked on staging.\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("verified"));
    }

    @Test
    void aDesignerWorksOnDesignTasksButNotQaOrReleases() throws Exception {
        projectRole("p-web", MARCUS, "ui_ux_designer");
        actAs(MARCUS);
        postJson("/api/projects/p-web/tasks", TASK).andExpect(status().isCreated());
        patchJson("/api/tasks/t-133", "{\"description\": \"Updated mockups attached.\"}").andExpect(status().isOk());
        getJson("/api/projects/p-web/test-cases").andExpect(status().isOk());
        getJson("/api/projects/p-web/releases").andExpect(status().isOk());
        postJson("/api/test-cases/tc-301/results", "{\"status\": \"passed\"}").andExpect(status().isForbidden());
        postJson("/api/projects/p-web/releases", "{\"version\": \"9.9.9\", \"name\": \"x\"}")
                .andExpect(status().isForbidden());
    }

    @Test
    void aViewerReadsButEveryChangeIsRefused() throws Exception {
        actAs(VIEWER);
        getJson("/api/projects/p-web/tasks").andExpect(status().isOk());
        postJson("/api/projects/p-web/tasks", TASK)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(AccessPolicy.VIEWER_MESSAGE));
        postJson("/api/channels/c-web-general/messages", "{\"body\": \"hi\"}").andExpect(status().isForbidden());
    }

    @Test
    void searchOnlyFindsWhatEachPersonMaySee() throws Exception {
        actAs(PRIYA); // not on Field Service
        mvc.perform(get("/api/search").param("q", "field service").with(signedIn()))
                .andExpect(jsonPath("$.results[?(@.type == 'project')]").isEmpty());
        actAs(VIEWER); // Hana: WEB and FLD, not PAY
        mvc.perform(get("/api/search").param("q", "refund").with(signedIn()))
                .andExpect(jsonPath("$.results[*].projectKey", not(hasItem("PAY"))));
        mvc.perform(get("/api/search").param("q", "leads").with(signedIn())) // a private channel she's not in
                .andExpect(jsonPath("$.results[*].title", not(hasItem("#leads"))));
    }

    @Test
    void aRemovedAccountsSessionEndsAndItCantSignInAgain() throws Exception {
        String hash = jdbc.queryForObject("select password_hash from users where id = ?", String.class, MEMBER);
        jdbc.update("update users set active = true, deactivated_at = null, password_hash = ?, password_changed_at = null"
                + " where id = 'u-7'", hash);
        MockHttpSession leo = signIn("leo.park@devflow.example", DEMO_PASSWORD);
        mvc.perform(get("/api/me").session(leo)).andExpect(status().isOk());

        // Deactivated more than 30 days ago, then removed by an admin.
        jdbc.update("update users set active = false, deactivated_at = utc_timestamp(3) - interval 40 day"
                + " where id = 'u-7'");
        MockHttpSession daniel = signIn("daniel.okafor@devflow.example", DEMO_PASSWORD);
        mvc.perform(delete("/api/admin/users/u-7").session(daniel).with(csrf())).andExpect(status().isOk());

        mvc.perform(get("/api/me").session(leo)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"leo.park@devflow.example\", \"password\": \"" + DEMO_PASSWORD + "\"}"))
                .andExpect(status().isUnauthorized());
        assertThat(count("select count(*) from users where id = 'u-7' and deleted_at is not null")).isEqualTo(1);
    }
}
