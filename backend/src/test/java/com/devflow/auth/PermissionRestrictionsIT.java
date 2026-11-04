package com.devflow.auth;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.Test;

/**
 * Granular permissions (Phase 5): effective permissions come from the workspace role, membership,
 * project role, ownership and explicit restrictions on a membership, and being an admin bypasses
 * no restriction or workflow check.
 */
class PermissionRestrictionsIT extends ApiIntegrationTest {

    private static final String MARCUS = "u-3";
    private static final String TASK = """
            {"title": "Tidy the footer links", "type": "task", "status": "todo", "priority": "low"}""";

    private void restrict(String projectId, String userId, String keys) {
        jdbc.update("update project_members set restrictions = ? where project_id = ? and user_id = ?", keys, projectId,
                userId);
    }

    @Test
    void aRestrictionTakesThatPermissionAwayInThatProjectOnly() throws Exception {
        restrict("p-web", MEMBER, "tasks.create");
        actAs(MEMBER); // Alex, Frontend Developer in Customer Portal and Payments API
        postJson("/api/projects/p-web/tasks", TASK)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("“Create tasks” is turned off for you in Customer Portal."
                        + " Ask its Project Manager or Team Lead if you need it."));
        postJson("/api/projects/p-pay/tasks", TASK).andExpect(status().isCreated());
        patchJson("/api/tasks/t-142", "{\"priority\": \"critical\"}").andExpect(status().isOk()); // editing still works

        getJson("/api/projects/permissions")
                .andExpect(jsonPath("$.p-web", not(hasItem("tasks.create"))))
                .andExpect(jsonPath("$.p-web", hasItem("tasks.update")))
                .andExpect(jsonPath("$.p-pay", hasItem("tasks.create")));
        getJson("/api/projects").andExpect(jsonPath("$[?(@.id == 'p-web')].memberRestrictions['u-1'][0]", contains("tasks.create")));
    }

    @Test
    void restrictionsApplyToAnAdminWhoIsAMember() throws Exception {
        restrict("p-web", ADMIN, "releases.deploy,bugs.verify");
        actAs(ADMIN); // Daniel: admin, Tech Lead of Customer Portal
        postJson("/api/releases/rel-web-2-13/deployments", "{\"environment\": \"staging\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("“Record deployments” is turned off for you in Customer Portal."
                        + " Ask its Project Manager or Team Lead if you need it."));
        getJson("/api/projects/permissions")
                .andExpect(jsonPath("$.p-web", not(hasItem("bugs.verify"))))
                .andExpect(jsonPath("$.p-web", hasItem("bugs.close")));
    }

    @Test
    void theProjectManagerPlansReleasesButOnlyTheTechLeadDeploys() throws Exception {
        jdbc.update("update project_members set project_role = 'project_manager' where project_id = 'p-pay'"
                + " and user_id = 'u-3'");
        actAs(MARCUS);
        postJson("/api/projects/p-pay/releases", "{\"version\": \"9.0.0\", \"name\": \"Big one\"}")
                .andExpect(status().isCreated());
        postJson("/api/releases/rel-pay-1-8-2/deployments", "{\"environment\": \"staging\"}")
                .andExpect(status().isForbidden());
        getJson("/api/projects/permissions")
                .andExpect(jsonPath("$.p-pay", hasItem("releases.manage")))
                .andExpect(jsonPath("$.p-pay", not(hasItem("releases.deploy"))));
    }

    @Test
    void leadsSetRestrictionsInMembersAndRoles() throws Exception {
        actAs(MANAGER); // Sofia: manager, Project Manager of Customer Portal
        putJson("/api/projects/p-web/members", """
                {"members": [
                  {"userId": "u-4", "projectRole": "project_manager"},
                  {"userId": "u-1", "projectRole": "frontend_developer", "restrictions": ["chat.manage_channels", "bugs.reopen"]},
                  {"userId": "u-2", "projectRole": "qa_engineer"},
                  {"userId": "u-3", "projectRole": "backend_developer"},
                  {"userId": "u-5", "projectRole": "tech_lead"},
                  {"userId": "u-6", "projectRole": "ui_ux_designer"}
                ]}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberRestrictions.u-1", contains("bugs.reopen", "chat.manage_channels")))
                .andExpect(jsonPath("$.memberRestrictions.u-2").doesNotExist());
        org.assertj.core.api.Assertions.assertThat(count(
                "select count(*) from audit_log where action = 'project.restrictions_changed' and summary like ?",
                "Restricted Alex% in Customer Portal: Reopen bugs, Manage channels")).isEqualTo(1);

        actAs(MEMBER);
        postJson("/api/projects/p-web/channels", "{\"name\": \"frontend\", \"description\": \"\"}")
                .andExpect(status().isForbidden());

        // Leaving restrictions out keeps them; an empty list lifts them.
        actAs(MANAGER);
        putJson("/api/projects/p-web/members", """
                {"members": [{"userId": "u-4", "projectRole": "project_manager"},
                  {"userId": "u-1", "projectRole": "frontend_developer"}, {"userId": "u-2", "projectRole": "qa_engineer"},
                  {"userId": "u-3", "projectRole": "backend_developer"}, {"userId": "u-5", "projectRole": "tech_lead"},
                  {"userId": "u-6", "projectRole": "ui_ux_designer"}]}""")
                .andExpect(jsonPath("$.memberRestrictions.u-1", contains("bugs.reopen", "chat.manage_channels")));
        putJson("/api/projects/p-web/members", """
                {"members": [{"userId": "u-4", "projectRole": "project_manager"},
                  {"userId": "u-1", "projectRole": "frontend_developer", "restrictions": []},
                  {"userId": "u-2", "projectRole": "qa_engineer"}, {"userId": "u-3", "projectRole": "backend_developer"},
                  {"userId": "u-5", "projectRole": "tech_lead"}, {"userId": "u-6", "projectRole": "ui_ux_designer"}]}""")
                .andExpect(jsonPath("$.memberRestrictions.u-1").doesNotExist());

        // Seeing the project can't be restricted, and keys must be real.
        putJson("/api/projects/p-web/members", """
                {"members": [{"userId": "u-4", "projectRole": "project_manager"},
                  {"userId": "u-1", "projectRole": null, "restrictions": ["projects.view"]}]}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['members.1.restrictions']").value("Choose permissions this project gives."));
    }

    @Test
    void nobodyRestrictsThemselvesAndOnlyManagersRestrictTheProtected() throws Exception {
        jdbc.update("update project_members set project_role = 'team_lead' where project_id = 'p-web' and user_id = 'u-3'");
        actAs(MARCUS); // a member who is Team Lead of Customer Portal
        String members = """
                {"members": [{"userId": "u-4", "projectRole": "project_manager"%s},
                  {"userId": "u-1", "projectRole": "frontend_developer"%s}, {"userId": "u-2", "projectRole": "qa_engineer"},
                  {"userId": "u-3", "projectRole": "team_lead"%s}, {"userId": "u-5", "projectRole": "tech_lead"%s},
                  {"userId": "u-6", "projectRole": "ui_ux_designer"}]}""";
        String none = "";
        String some = ", \"restrictions\": [\"tasks.assign\"]";
        putJson("/api/projects/p-web/members", members.formatted(none, none, some, none))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail")
                        .value("You can’t change your own restrictions. Ask a manager, an admin or another lead."));
        for (String protectedOne : new String[] {members.formatted(some, none, none, none),
                members.formatted(none, none, none, some)}) { // the Project Manager; an admin
            putJson("/api/projects/p-web/members", protectedOne)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.detail")
                            .value("Only managers and admins can restrict a Project Manager, a manager or an admin."));
        }
        putJson("/api/projects/p-web/members", members.formatted(none, some, none, none)).andExpect(status().isOk());
    }

    @Test
    void anyoneInAPrivateChannelCanLeaveItEvenWithoutManagingChannels() throws Exception {
        restrict("p-web", ADMIN, "chat.manage_channels");
        actAs(ADMIN); // in #leads with Sofia
        putJson("/api/channels/c-web-leads/members", "{\"memberIds\": [\"u-4\", \"u-5\", \"u-1\"]}")
                .andExpect(status().isForbidden());
        putJson("/api/channels/c-web-leads/members", "{\"memberIds\": [\"u-4\"]}").andExpect(status().isOk());
    }

    @Test
    void peopleAndRolesAreForAdminsKeyByKey() throws Exception {
        actAs(MANAGER);
        getJson("/api/admin/users").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Only admins can see every account."));
        patchJson("/api/admin/users/u-1", "{\"active\": false}").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Only admins can deactivate or reactivate accounts."));
        actAs(ADMIN);
        getJson("/api/admin/users").andExpect(status().isOk());
    }
}
