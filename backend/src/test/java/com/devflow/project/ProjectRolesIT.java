package com.devflow.project;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

class ProjectRolesIT extends ApiIntegrationTest {

    private static final String PRIYA = "u-2";
    private static final String MARCUS = "u-3";

    /** Customer Portal's demo members with their roles, as a PUT body; `changes` replaces parts of it. */
    private static String webMembers(String... replacements) {
        String body = """
                {"members": [
                  {"userId": "u-1", "projectRole": "frontend_developer"},
                  {"userId": "u-2", "projectRole": "qa_engineer"},
                  {"userId": "u-3", "projectRole": "backend_developer"},
                  {"userId": "u-4", "projectRole": "project_manager"},
                  {"userId": "u-5", "projectRole": "tech_lead"},
                  {"userId": "u-6", "projectRole": "ui_ux_designer"}
                ]}""";
        for (int i = 0; i < replacements.length; i += 2) {
            body = body.replace(replacements[i], replacements[i + 1]);
        }
        return body;
    }

    private ResultActions putMembers(String body) throws Exception {
        return putJson("/api/projects/p-web/members", body);
    }

    @Test
    void projectsListTheirMembersRoles() throws Exception {
        getJson("/api/projects")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == 'p-web')].memberRoles.u-2", hasItem("qa_engineer")))
                .andExpect(jsonPath("$[?(@.id == 'p-web')].memberRoles.u-4", hasItem("project_manager")))
                .andExpect(jsonPath("$[?(@.id == 'p-pay')].memberRoles.u-5", hasItem("tech_lead")))
                // memberIds is unchanged, in order
                .andExpect(jsonPath("$[?(@.id == 'p-web')].memberIds[0]", hasItem("u-1")));
    }

    @Test
    void adminsChangeRolesAndEachChangeIsAudited() throws Exception {
        actAs(ADMIN);
        putMembers(webMembers("\"u-2\", \"projectRole\": \"qa_engineer\"", "\"u-2\", \"projectRole\": \"team_lead\""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberRoles.u-2").value("team_lead"));
        getJson("/api/admin/audit-log?size=5")
                .andExpect(jsonPath("$.items[0].targetType").value("project"))
                .andExpect(jsonPath("$.items[0].targetId").value("p-web"))
                .andExpect(jsonPath("$.items[0].action").value("project.role_changed"))
                .andExpect(jsonPath("$.items[0].summary")
                        .value("Changed Priya Natarajan’s role in Customer Portal from QA Engineer to Team Lead"))
                .andExpect(jsonPath("$.items[0].actorId").value(ADMIN));
    }

    @Test
    void nobodyChangesTheirOwnProjectRole() throws Exception {
        actAs(ADMIN);
        putMembers(webMembers("\"u-5\", \"projectRole\": \"tech_lead\"", "\"u-5\", \"projectRole\": \"qa_engineer\""))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail")
                        .value("You can’t change your own project role. Ask a manager, an admin or another lead."));
        // Removing yourself is fine.
        putMembers(webMembers(",\n  {\"userId\": \"u-5\", \"projectRole\": \"tech_lead\"}", ""))
                .andExpect(status().isOk());
    }

    @Test
    void membersViewersAndOtherRolesCannotChangeMembers() throws Exception {
        actAs(MEMBER); // Frontend Developer
        putMembers(webMembers()).andExpect(status().isForbidden());
        actAs(VIEWER); // UI/UX Designer, but a viewer: a project role never lifts that
        putMembers(webMembers()).andExpect(status().isForbidden());
        postJson("/api/projects/p-web/tasks", "{\"title\": \"Viewer task\", \"type\": \"task\", "
                + "\"status\": \"todo\", \"priority\": \"low\"}").andExpect(status().isForbidden());
        actAs(MARCUS); // Backend Developer
        putMembers(webMembers()).andExpect(status().isForbidden());
    }

    @Test
    void aTeamLeadManagesMembersButNotTheProjectManager() throws Exception {
        actAs(ADMIN);
        putMembers(webMembers("\"u-3\", \"projectRole\": \"backend_developer\"", "\"u-3\", \"projectRole\": \"team_lead\""))
                .andExpect(status().isOk());

        actAs(MARCUS); // now Team Lead of Customer Portal
        String lead = "\"u-3\", \"projectRole\": \"team_lead\"";
        putMembers(webMembers("\"u-3\", \"projectRole\": \"backend_developer\"", lead,
                "\"u-1\", \"projectRole\": \"frontend_developer\"", "\"u-1\", \"projectRole\": \"backend_developer\""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberRoles.u-1").value("backend_developer"));

        // Making someone Project Manager, changing the Project Manager or removing them: managers and admins only.
        String pmOnly = "Only managers and admins can add, change or remove a Project Manager.";
        putMembers(webMembers("\"u-3\", \"projectRole\": \"backend_developer\"", lead,
                "\"u-2\", \"projectRole\": \"qa_engineer\"", "\"u-2\", \"projectRole\": \"project_manager\""))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(pmOnly));
        putMembers(webMembers("\"u-3\", \"projectRole\": \"backend_developer\"", lead,
                "\"u-4\", \"projectRole\": \"project_manager\"", "\"u-4\", \"projectRole\": \"tech_lead\""))
                .andExpect(status().isForbidden());
        putMembers(webMembers("\"u-3\", \"projectRole\": \"backend_developer\"", lead,
                ",\n  {\"userId\": \"u-4\", \"projectRole\": \"project_manager\"}", ""))
                .andExpect(status().isForbidden());
        // Nor their own role.
        putMembers(webMembers("\"u-3\", \"projectRole\": \"backend_developer\"", "\"u-3\", \"projectRole\": \"tech_lead\""))
                .andExpect(status().isForbidden());

        // A Team Lead of one project has no say in another.
        putJson("/api/projects/p-pay/members", "{\"members\": [{\"userId\": \"u-3\", \"projectRole\": null}]}")
                .andExpect(status().isForbidden());
    }

    @Test
    void theMemberListIsValidated() throws Exception {
        actAs(ADMIN);
        putJson("/api/projects/p-web/members", """
                {"members": [{"userId": "u-1", "projectRole": "wizard"}, {"userId": "u-1"}, {"userId": "u-99"}]}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['members.0.projectRole']").value("Choose a project role."))
                .andExpect(jsonPath("$.errors['members.1.userId']").value("Alex Rivera is listed twice."))
                .andExpect(jsonPath("$.errors['members.2.userId']").value("Choose people from this workspace."));
        putJson("/api/projects/p-web/members", "{\"members\": []}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.members").value("Add at least one team member."));
        putJson("/api/projects/p-nope/members", webMembers()).andExpect(status().isNotFound());
    }

    @Test
    void editingTheProjectKeepsRolesAndAuditsWhoLeft() throws Exception {
        actAs(MANAGER);
        patchJson("/api/projects/p-web", "{\"memberIds\": [\"u-1\", \"u-2\", \"u-3\", \"u-4\", \"u-5\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberRoles.u-2").value("qa_engineer"))
                .andExpect(jsonPath("$.memberRoles.u-6").doesNotExist());
        actAs(ADMIN);
        getJson("/api/admin/audit-log?size=3")
                .andExpect(jsonPath("$.items[*].summary", hasItems("Removed Hana Kim from Customer Portal")));
        // A new member joins without a project role (an admin: Sofia isn't on PAY).
        actAs(ADMIN);
        patchJson("/api/projects/p-pay", "{\"memberIds\": [\"u-1\", \"u-2\", \"u-3\", \"u-5\", \"u-6\"]}")
                .andExpect(jsonPath("$.memberRoles.u-6").doesNotExist())
                .andExpect(jsonPath("$.memberRoles.u-2").value("qa_engineer"));
    }
}
