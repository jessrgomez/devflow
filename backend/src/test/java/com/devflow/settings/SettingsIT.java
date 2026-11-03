package com.devflow.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

/** Settings (step 4d): your profile and notifications, project settings, and the workspace's. */
class SettingsIT extends ApiIntegrationTest {

    @Test
    void everyoneEditsTheirOwnProfileButNotTheirEmailOrRole() throws Exception {
        actAs(VIEWER); // viewers too: it's their own profile
        patchJson("/api/me", """
                {"name": " Hana Kimura ", "title": "Product Designer", "avatarColor": "#6e4bd8",
                 "email": "someone@else.example", "role": "admin"}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Hana Kimura"))
                .andExpect(jsonPath("$.initials").value("HK"))
                .andExpect(jsonPath("$.title").value("Product Designer"))
                .andExpect(jsonPath("$.avatarColor").value("#6e4bd8"))
                .andExpect(jsonPath("$.email").value("hana.kim@devflow.example"))
                .andExpect(jsonPath("$.role").value("viewer"));

        patchJson("/api/me", "{\"name\": \"H\", \"avatarColor\": \"red\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.avatarColor").value("Choose a color."))
                .andExpect(jsonPath("$.errors.name").exists());
    }

    @Test
    void notificationsYouTurnOffAreNotSent() throws Exception {
        getJson("/api/me/preferences")
                .andExpect(jsonPath("$.mentions").value(true))
                .andExpect(jsonPath("$.assigned").value(true));
        patchJson("/api/me/preferences", "{\"mentions\": false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mentions").value(false))
                .andExpect(jsonPath("$.discussions").value(true));

        actAs("u-2"); // Priya mentions Alex, then assigns him a bug
        postJson("/api/channels/c-web-general/messages", "{\"body\": \"@Alex Rivera can you look?\"}")
                .andExpect(status().isCreated());
        assertThat(count("select count(*) from notifications where user_id = 'u-1' and type = 'mention'"
                + " and created_at > utc_timestamp(3) - interval 1 minute")).isZero();
        actAs(ADMIN);
        patchJson("/api/tasks/t-152", "{\"assigneeId\": \"u-1\"}").andExpect(status().isOk());
        assertThat(count("select count(*) from notifications where user_id = 'u-1' and type = 'assigned'"
                + " and created_at > utc_timestamp(3) - interval 1 minute")).isEqualTo(1);
    }

    @Test
    void theProjectManagerAndManagersEditTheirProjectsSettings() throws Exception {
        jdbc.update("update users set role = 'member' where id = 'u-4'"); // Sofia, as a member who is PM of WEB
        actAs(MANAGER);
        getJson("/api/projects/permissions").andExpect(jsonPath("$.p-web", hasItem("settings.manage_project")));
        patchJson("/api/projects/p-web", "{\"name\": \"Customer Portal 2\", \"color\": \"#6e4bd8\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Customer Portal 2"));

        actAs(MEMBER); // a developer: no project settings
        patchJson("/api/projects/p-web", "{\"description\": \"Hacked\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail")
                        .value("Only managers, admins and the project’s Project Manager can change its settings."));
    }

    @Test
    void onlyAdminsChangeTheWorkspaceAndItsAudited() throws Exception {
        getJson("/api/workspace").andExpect(jsonPath("$.name").value("DevFlow"))
                .andExpect(jsonPath("$.sessionTimeoutMinutes").value(480));
        getJson("/api/admin/settings").andExpect(status().isForbidden());
        actAs(MANAGER);
        patchJson("/api/admin/settings", "{\"workspaceName\": \"Mine\"}").andExpect(status().isForbidden());

        actAs(ADMIN);
        getJson("/api/admin/settings")
                .andExpect(jsonPath("$.security.passwordMinLength").value(10))
                .andExpect(jsonPath("$.security.accountRemovalDays").value(30))
                .andExpect(jsonPath("$.security.csrfProtection").value(true))
                .andExpect(jsonPath("$.sessionTimeoutChoices", hasItem(60)));
        patchJson("/api/admin/settings", "{\"workspaceName\": \"Acme Engineering\", \"sessionTimeoutMinutes\": 60}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Acme Engineering"));
        patchJson("/api/admin/settings", "{\"sessionTimeoutMinutes\": 61, \"workspaceName\": \"A\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.sessionTimeoutMinutes").value("Choose 1, 4, 8, 12 or 24 hours."))
                .andExpect(jsonPath("$.errors.workspaceName").value("Use at least 2 characters."));
        getJson("/api/admin/audit-log").andExpect(jsonPath("$.items[*].summary", hasItem(
                "Changed the workspace name from “DevFlow” to “Acme Engineering” and session timeout from 8 hours"
                        + " to 1 hour")));

        actAs(MEMBER);
        getJson("/api/workspace").andExpect(jsonPath("$.name").value("Acme Engineering"));
    }

    @Test
    void aNewSignInLastsAsLongAsTheWorkspaceSays() throws Exception {
        jdbc.update("update workspace_settings set session_timeout_minutes = 60 where id = 1");
        MvcResult result = mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"alex.rivera@devflow.example\", \"password\": \"" + DEMO_PASSWORD + "\"}"))
                .andExpect(status().isOk()).andReturn();
        assertThat(result.getRequest().getSession(false).getMaxInactiveInterval()).isEqualTo(3600);
    }
}
