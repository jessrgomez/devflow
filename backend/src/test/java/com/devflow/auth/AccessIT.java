package com.devflow.auth;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.Test;

/**
 * What each role may change. Demo projects: WEB has everyone; PAY has u-1,
 * u-2, u-3, u-5; FLD has u-1, u-4, u-6. Marcus (u-3) is a member who isn't in FLD.
 */
class AccessIT extends ApiIntegrationTest {

    private static final String MARCUS = "u-3";
    private static final String NEW_TASK = """
            {"title": "Role check", "type": "task", "status": "todo", "priority": "low"}""";

    @Test
    void viewersCanReadEverythingButChangeNothing() throws Exception {
        actAs(VIEWER);
        getJson("/api/projects").andExpect(status().isOk());
        getJson("/api/projects/p-web/tasks").andExpect(status().isOk());
        getJson("/api/projects/p-web/test-cases").andExpect(status().isOk());

        postJson("/api/projects/p-web/tasks", NEW_TASK)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(AccessPolicy.VIEWER_MESSAGE));
        patchJson("/api/tasks/t-142", "{\"status\": \"done\"}").andExpect(status().isForbidden());
        postJson("/api/projects/p-web/test-cases", "{\"title\": \"Viewer case\"}").andExpect(status().isForbidden());
        postJson("/api/test-cases/tc-311/results", "{\"status\": \"passed\"}").andExpect(status().isForbidden());
        postJson("/api/projects/p-web/channels", "{\"name\": \"viewers\"}").andExpect(status().isForbidden());

        // Reading your own notifications and marking things read is still fine.
        getJson("/api/notifications").andExpect(status().isOk());
    }

    @Test
    void membersWorkOnlyInTheirOwnProjects() throws Exception {
        actAs(MARCUS);
        postJson("/api/projects/p-web/tasks", NEW_TASK).andExpect(status().isCreated());
        postJson("/api/projects/p-fld/tasks", NEW_TASK)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Only members of this project can make changes here."));
        postJson("/api/projects/p-fld/channels", "{\"name\": \"marcus\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Only members of this project can add channels."));

        postJson("/api/projects", """
                {"name": "Side Project", "key": "SIDE", "color": "#344054", "memberIds": ["u-3"]}""")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Only managers and admins can create or change projects."));
        patchJson("/api/projects/p-web", "{\"name\": \"Renamed\"}").andExpect(status().isForbidden());
    }

    @Test
    void managersRunTheProjectsTheyreOnOnly() throws Exception {
        actAs(MANAGER); // Sofia: on WEB and FLD, not PAY
        postJson("/api/projects/p-web/tasks", NEW_TASK).andExpect(status().isCreated());
        patchJson("/api/projects/p-web", "{\"name\": \"Customer Portal 2\"}").andExpect(status().isOk());
        postJson("/api/projects/p-pay/tasks", NEW_TASK).andExpect(status().isForbidden());
        patchJson("/api/projects/p-pay", "{\"name\": \"Payments Platform\"}").andExpect(status().isForbidden());
        postJson("/api/admin/users", "{}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Only admins can manage people and roles."));
    }

    @Test
    void onlyAdminsManagePeople() throws Exception {
        actAs(MEMBER);
        patchJson("/api/admin/users/u-2", "{\"role\": \"admin\"}").andExpect(status().isForbidden());
        putJson("/api/admin/users/u-2/password", "{\"password\": \"a-new-password-123\"}")
                .andExpect(status().isForbidden());

        actAs(ADMIN);
        patchJson("/api/admin/users/u-2", "{\"role\": \"manager\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("manager"));
    }
}
