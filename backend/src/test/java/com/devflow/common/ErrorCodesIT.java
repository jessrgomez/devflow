package com.devflow.common;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/**
 * Every error answer carries a stable "code" (ErrorCodes) next to its message, so a client acting
 * without a person reading the message (the Android app replaying offline changes) knows why.
 */
class ErrorCodesIT extends ApiIntegrationTest {

    private static final String NEW_TASK = """
            {"title": "Offline sync", "description": "", "type": "task", "status": "todo",
             "priority": "low", "assigneeId": null, "dueDate": null, "storyPoints": null}""";

    @Test
    void signInAndSessionErrors() throws Exception {
        actAs(null);
        getJson("/api/projects")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"))
                .andExpect(jsonPath("$.detail").value("Sign in to continue."));

        actAs(MEMBER);
        mvc.perform(post("/api/projects/p-web/tasks").with(signedIn())
                        .contentType(MediaType.APPLICATION_JSON).content(NEW_TASK)) // no CSRF token
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("csrf_failed"));
    }

    @Test
    void refusalsSayWhy() throws Exception {
        actAs("u-3"); // not on Field Service App
        getJson("/api/projects/p-fld/tasks")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("not_member"));

        actAs(VIEWER); // on Customer Portal, with a read-only role
        patchJson("/api/tasks/t-142", "{\"priority\": \"low\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("read_only"));

        actAs(MEMBER);
        jdbc.update("update project_members set restrictions = 'tasks.create' where project_id = 'p-web'"
                + " and user_id = ?", MEMBER);
        postJson("/api/projects/p-web/tasks", NEW_TASK)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("restricted"));

        jdbc.update("delete from role_permissions where scope = 'project' and role = 'member' and permission = 'qa.view'");
        getJson("/api/projects/p-web/test-cases")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("module_unavailable"));
    }

    @Test
    void requestErrors() throws Exception {
        postJson("/api/projects/p-web/tasks", "{\"title\": \"ab\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_failed"))
                .andExpect(jsonPath("$.errors.title").exists());
        postJson("/api/projects/p-web/tasks", "{not json")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_request"));
        postJson("/api/projects/p-nope/tasks", NEW_TASK)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("not_found"));
        getJson("/api/no-such-thing")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("not_found"));
        deleteRequest("/api/projects/p-web/tasks")
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("http_405"));
    }
}
