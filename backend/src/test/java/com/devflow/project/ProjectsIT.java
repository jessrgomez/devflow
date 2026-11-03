package com.devflow.project;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.Test;

class ProjectsIT extends ApiIntegrationTest {

    @Test
    void createsAProjectWithAnIdFromItsKey() throws Exception {
        actAs(MANAGER);
        postJson("/api/projects", """
                {"name": " Billing ", "key": "BIL", "description": " Invoices ", "color": "#c11574",
                 "memberIds": ["u-2", "u-1", "u-2"]}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("p-bil"))
                .andExpect(jsonPath("$.name").value("Billing"))
                .andExpect(jsonPath("$.description").value("Invoices"))
                .andExpect(jsonPath("$.memberIds", contains("u-4", "u-2", "u-1"))); // the manager joins it

        getJson("/api/projects").andExpect(jsonPath("$[*].key", hasItem("BIL")));
        getJson("/api/projects/stats")
                .andExpect(jsonPath("$[?(@.projectId == 'p-bil')].totalCount").value(0));
    }

    @Test
    void rejectsInvalidProjectsWithTheFormsMessages() throws Exception {
        actAs(ADMIN); // admins don't join the projects they create, so an empty team is refused
        postJson("/api/projects", """
                {"name": "customer portal", "key": "WEB", "description": "", "color": "red", "memberIds": []}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Another project already uses this name."))
                .andExpect(jsonPath("$.errors.name").value("Another project already uses this name."))
                .andExpect(jsonPath("$.errors.key").value("WEB is already used by another project."))
                .andExpect(jsonPath("$.errors.color").value("Choose a color."))
                .andExpect(jsonPath("$.errors.memberIds").value("Add at least one team member."));

        postJson("/api/projects", """
                {"name": "Billing", "key": "bil", "color": "#c11574", "memberIds": ["u-1", "u-99"]}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.key").value("Use 2 to 5 capital letters, like WEB or PAY."))
                .andExpect(jsonPath("$.errors.memberIds").value("Choose people from this workspace."));
    }

    @Test
    void updatesFieldsAndMemberOrderButNotTheKey() throws Exception {
        actAs(ADMIN);
        patchJson("/api/projects/p-pay", """
                {"name": "Payments Platform", "key": "PAY", "memberIds": ["u-5", "u-3", "u-2", "u-1"]}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Payments Platform"))
                .andExpect(jsonPath("$.color").value("#00706a"))
                .andExpect(jsonPath("$.memberIds", contains("u-5", "u-3", "u-2", "u-1")));
        getJson("/api/projects/p-pay/members").andExpect(jsonPath("$[*].id", contains("u-5", "u-3", "u-2", "u-1")));

        patchJson("/api/projects/p-pay", "{\"key\": \"PAYX\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.key").value("The key can’t change after the project is created."));
        patchJson("/api/projects/p-pay", "{\"memberIds\": \"u-1\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.memberIds").value("This value has the wrong type."));
        patchJson("/api/projects/p-nope", "{\"name\": \"Nope\"}").andExpect(status().isNotFound());
    }
}
