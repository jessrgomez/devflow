package com.devflow.user;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;

/** Admins managing people: accounts, roles, deactivation and password resets. */
class AccountsIT extends ApiIntegrationTest {

    @BeforeEach
    void signInAsTheAdmin() {
        actAs(ADMIN);
    }

    @Test
    void createsAnAccountThatCanSignIn() throws Exception {
        postJson("/api/admin/users", """
                {"name": " Grace Liu ", "email": " Grace.Liu@DevFlow.example ", "title": "QA Lead",
                 "role": "member", "password": "first-day-password"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Grace Liu"))
                .andExpect(jsonPath("$.email").value("grace.liu@devflow.example"))
                .andExpect(jsonPath("$.initials").value("GL"))
                .andExpect(jsonPath("$.role").value("member"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        getJson("/api/users").andExpect(jsonPath("$[*].email", hasItem("grace.liu@devflow.example")));
        MockHttpSession grace = signIn("grace.liu@devflow.example", "first-day-password");
        mvc.perform(get("/api/auth/session").session(grace)).andExpect(jsonPath("$.user.role").value("member"));
    }

    @Test
    void rejectsInvalidAccountsWithTheFormsMessages() throws Exception {
        postJson("/api/admin/users", """
                {"name": "G", "email": "ALEX.RIVERA@devflow.example", "title": "", "role": "owner",
                 "password": "short"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").value("Use at least 2 characters."))
                .andExpect(jsonPath("$.errors.email").value("Someone in this workspace already uses this email."))
                .andExpect(jsonPath("$.errors.role").value("Choose a role."))
                .andExpect(jsonPath("$.errors.password").value("Use at least 10 characters."));
        postJson("/api/admin/users", """
                {"name": "Grace Liu", "email": "grace@", "role": "viewer", "password": "grace@"}""")
                .andExpect(jsonPath("$.errors.email").value("Enter a valid email address, like name@company.com."))
                .andExpect(jsonPath("$.errors.password").value("Use at least 10 characters."));
    }

    @Test
    void theWorkspaceAlwaysKeepsAnActiveAdmin() throws Exception {
        patchJson("/api/admin/users/u-5", "{\"active\": false}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.active").value("You can't deactivate your own account."));
        patchJson("/api/admin/users/u-5", "{\"role\": \"manager\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.role")
                        .value("Keep at least one active admin, so someone can manage the workspace."));

        patchJson("/api/admin/users/u-4", "{\"role\": \"admin\"}").andExpect(status().isOk());
        patchJson("/api/admin/users/u-5", "{\"role\": \"manager\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("manager"));
    }

    @Test
    void deactivatedPeopleStayVisibleOnTheirWork() throws Exception {
        patchJson("/api/admin/users/u-3", "{\"active\": false}").andExpect(status().isOk());
        getJson("/api/users").andExpect(jsonPath("$[?(@.id == 'u-3')].active").value(false));
        getJson("/api/projects/p-web/tasks").andExpect(jsonPath("$[?(@.key == 'WEB-147')].assigneeId").value("u-3"));
        patchJson("/api/admin/users/u-3", "{\"active\": \"no\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.active").value("This value has the wrong type."));
    }

    @Test
    void resettingAPasswordSignsThePersonOut() throws Exception {
        MockHttpSession priya = signIn("priya.natarajan@devflow.example", DEMO_PASSWORD);
        putJson("/api/admin/users/u-2/password", "{\"password\": \"temporary-password-9\"}")
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/projects").session(priya)).andExpect(status().isUnauthorized());
        signIn("priya.natarajan@devflow.example", "temporary-password-9");

        putJson("/api/admin/users/u-2/password", "{\"password\": \"tiny\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.password").value("Use at least 10 characters."));
        putJson("/api/admin/users/u-nope/password", "{\"password\": \"temporary-password-9\"}")
                .andExpect(status().isNotFound());
    }
}
