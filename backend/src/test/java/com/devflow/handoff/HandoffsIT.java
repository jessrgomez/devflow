package com.devflow.handoff;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.Test;

class HandoffsIT extends ApiIntegrationTest {

    @Test
    void theDeveloperHandsATaskOverToQaAndCanRewriteIt() throws Exception {
        getJson("/api/tasks/t-142/handoff").andExpect(status().isNoContent());

        putJson("/api/tasks/t-142/handoff", """
                {"whatChanged": " Invoice table with sorting ", "howToTest": "Open Billing > Invoices, sort by amount.",
                 "environment": "staging", "notes": ""}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.taskId").value("t-142"))
                .andExpect(jsonPath("$.projectId").value("p-web"))
                .andExpect(jsonPath("$.whatChanged").value("Invoice table with sorting"))
                .andExpect(jsonPath("$.environment").value("staging"))
                .andExpect(jsonPath("$.writtenById").value(MEMBER));
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].type").value("handoff"))
                .andExpect(jsonPath("$[0].action").value("handed over"))
                .andExpect(jsonPath("$[0].target").value("WEB-142"))
                .andExpect(jsonPath("$[0].detail").value("to QA"));

        // Written again (after QA sent it back): replaced, not added.
        putJson("/api/tasks/t-142/handoff", """
                {"whatChanged": "Sorting fixed for amounts over 1,000", "howToTest": "Same as before", "environment": ""}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.environment").doesNotExist())
                .andExpect(jsonPath("$.notes").value(""));
        getJson("/api/projects/p-web/handoffs")
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].whatChanged").value("Sorting fixed for amounts over 1,000"));
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("updated the QA handoff of"));

        // QA (and anyone who can see the task) reads it.
        actAs(VIEWER);
        getJson("/api/tasks/t-142/handoff")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.howToTest").value("Same as before"));
    }

    @Test
    void rejectsInvalidHandoffsWithTheFormsMessages() throws Exception {
        putJson("/api/tasks/t-142/handoff", """
                {"whatChanged": "  ", "howToTest": "", "environment": "production"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.whatChanged").value("Say what changed, so QA knows what to look at."))
                .andExpect(jsonPath("$.errors.howToTest").value("Say how to test it: the steps, or the screen to open."))
                .andExpect(jsonPath("$.errors.environment")
                        .value("Choose development, staging or uat, or leave it empty."));
        putJson("/api/tasks/t-142/handoff", """
                {"whatChanged": "x", "howToTest": "y", "notes": "%s"}""".formatted("n".repeat(1001)))
                .andExpect(jsonPath("$.errors.notes").value("Keep the notes under 1000 characters."));
    }

    @Test
    void bugsHaveNoHandoff() throws Exception {
        actAs(ADMIN);
        putJson("/api/tasks/t-147/handoff", """
                {"whatChanged": "x", "howToTest": "y"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.task")
                        .value("Bugs carry their own steps to reproduce, so they don’t need a QA handoff."));
        getJson("/api/tasks/t-147/handoff").andExpect(status().isNoContent());
    }

    @Test
    void viewersReadButDoNotWrite() throws Exception {
        actAs(VIEWER);
        putJson("/api/tasks/t-142/handoff", """
                {"whatChanged": "x", "howToTest": "y"}""")
                .andExpect(status().isForbidden());
        getJson("/api/tasks/t-142/handoff").andExpect(status().isNoContent());
    }
}
