package com.devflow.common;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/** Things every endpoint shares: the error format, timestamps and CORS. */
class ApiFormatIT extends ApiIntegrationTest {

    @Test
    void timestampsAreUtcWithMilliseconds() throws Exception {
        getJson("/api/projects/p-web/tasks")
                .andExpect(jsonPath("$[*].updatedAt", everyItem(matchesPattern("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z"))))
                .andExpect(jsonPath("$[?(@.dueDate != null)].dueDate", everyItem(matchesPattern("\\d{4}-\\d{2}-\\d{2}"))));
    }

    @Test
    void errorsAreProblemDetailsWithAReadableMessage() throws Exception {
        postJson("/api/projects/p-web/tasks", "{not json")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("The request body isn't valid JSON, or a field has the wrong type."));
        getJson("/api/nothing-here")
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        getJson("/api/projects/p-nope/channels")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Project \"p-nope\" was not found."));
    }

    @Test
    void theViteDevServerMayCallTheApi() throws Exception {
        mvc.perform(options("/api/tasks/t-142")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "PATCH"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
        mvc.perform(options("/api/tasks/t-142")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "PATCH"))
                .andExpect(status().isForbidden());
    }
}
