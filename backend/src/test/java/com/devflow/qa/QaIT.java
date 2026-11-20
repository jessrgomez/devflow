package com.devflow.qa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

class QaIT extends ApiIntegrationTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 1, 2, 3};

    private static MockMultipartFile resultPart(String json) {
        return new MockMultipartFile("result", "", MediaType.APPLICATION_JSON_VALUE,
                json.getBytes(StandardCharsets.UTF_8));
    }

    /** Daniel: an admin who is the Tech Lead of Customer Portal and Payments API (see ProjectPermissions). */
    @BeforeEach
    void actAsTechLead() {
        actAs(ADMIN);
    }

    @Test
    void testsAreWrittenAndRunByQaLeadsAndMembersWithoutARole() throws Exception {
        String qaOnly = "Only the project’s QA Engineers, Team Lead, Tech Lead and members without a project role"
                + " can write and run tests.";
        actAs(MEMBER); // Frontend Developer
        postJson("/api/projects/p-web/test-cases", """
                {"title": "Export invoices", "suite": "Invoices", "priority": "high",
                 "steps": [{"action": "Export", "expected": "A CSV"}]}""")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(qaOnly));
        postJson("/api/test-cases/tc-311/results", "{\"status\": \"passed\"}").andExpect(status().isForbidden());

        actAs("u-2"); // Priya, QA Engineer: runs tests and hands off bugs, but can't assign them to others
        postJson("/api/test-cases/tc-311/results", """
                {"status": "failed", "notes": "Broken", "handoff": {"type": "create", "title": "Saved card fails",
                 "priority": "high", "assigneeId": "u-3"}}""")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.startsWith(
                        "Only the project’s Project Manager, Team Lead or Tech Lead can assign work")));
        postJson("/api/test-cases/tc-311/results", """
                {"status": "failed", "notes": "Broken", "handoff": {"type": "create", "title": "Saved card fails",
                 "priority": "high"}}""")
                .andExpect(status().isCreated());
    }

    @Test
    void createsAndEditsTestCases() throws Exception {
        postJson("/api/projects/p-web/test-cases", """
                {"title": "Export invoices as CSV", "suite": "Invoices", "priority": "high", "taskId": "t-142",
                 "preconditions": "", "steps": [{"action": " Open invoices ", "expected": "A list"}]}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.key").value("TC-343"))
                .andExpect(jsonPath("$.steps[0].action").value("Open invoices"))
                .andExpect(jsonPath("$.createdById").value(ADMIN));

        patchJson("/api/test-cases/tc-301", """
                {"steps": [{"action": "a", "expected": "b"}, {"action": "c", "expected": "d"}]}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.steps", hasSize(2)))
                .andExpect(jsonPath("$.title").value("Guest checkout with a new card"));

        postJson("/api/projects/p-web/test-cases", """
                {"title": "Export", "suite": "", "priority": "urgent", "taskId": "t-p55",
                 "steps": [{"action": "", "expected": "x"}]}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.suite").value("Enter a suite, for example “Checkout”."))
                .andExpect(jsonPath("$.errors.priority").value("Choose a priority."))
                .andExpect(jsonPath("$.errors.taskId").value("Choose a task in this project."))
                .andExpect(jsonPath("$.errors['steps.0.action']").value("Describe what to do."));
    }

    @Test
    void aFailedResultHandsOffANewBugWithItsEvidence() throws Exception {
        String body = mvc.perform(multipart("/api/test-cases/tc-311/results").with(signedIn()).with(csrf())
                        .file(new MockMultipartFile("files", "screen.png", "application/octet-stream", PNG))
                        .file(new MockMultipartFile("files", "C:\\logs\\console.log", "text/plain",
                                "TypeError: x is undefined".getBytes(StandardCharsets.UTF_8)))
                        .file(resultPart("""
                                {"status": "failed", "notes": " Pay now stays disabled ",
                                 "links": [{"url": "https://ci.example.com/runs/1", "name": ""}],
                                 "handoff": {"type": "create", "title": "Saved card fails on Safari",
                                             "priority": "high", "assigneeId": "u-3"}}""")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bugTask.key").value("WEB-153"))
                .andExpect(jsonPath("$.bugTask.type").value("bug"))
                .andExpect(jsonPath("$.bugTask.status").value("todo"))
                .andExpect(jsonPath("$.bugTask.description", containsString("Found by test case TC-311")))
                .andExpect(jsonPath("$.bugTask.description",
                        containsString("Actual result:\nPay now stays disabled")))
                .andExpect(jsonPath("$.bugTask.description",
                        containsString("Evidence links:\n- https://ci.example.com/runs/1")))
                .andExpect(jsonPath("$.bugTask.description",
                        containsString("2 evidence files are attached to the TC-311 result in the QA Center.")))
                .andExpect(jsonPath("$.result.notes").value("Pay now stays disabled"))
                .andExpect(jsonPath("$.result.evidence", hasSize(3)))
                .andExpect(jsonPath("$.result.evidence[0].name").value("screen.png"))
                .andExpect(jsonPath("$.result.evidence[0].contentType").value("image/png"))
                .andExpect(jsonPath("$.result.evidence[1].name").value("console.log"))
                .andExpect(jsonPath("$.result.evidence[2].type").value("link"))
                .andExpect(jsonPath("$.result.evidence[2].name").value("ci.example.com/runs/1"))
                .andExpect(jsonPath("$.result.evidence[2].contentType").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        assertThat((String) JsonPath.read(body, "$.result.bugTaskId")).isEqualTo(JsonPath.read(body, "$.bugTask.id"));
        String pngUrl = JsonPath.read(body, "$.result.evidence[0].url");
        assertThat(pngUrl).matches("http://localhost/api/evidence/ev-[0-9a-f-]+/content");
        mvc.perform(get(pngUrl.replace("http://localhost", "")).with(signedIn()))
                .andExpect(status().isOk())
                .andExpect(content().bytes(PNG))
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", containsString("sandbox")));
        String logUrl = JsonPath.read(body, "$.result.evidence[1].url");
        mvc.perform(get(logUrl.replace("http://localhost", "")).with(signedIn()))
                .andExpect(header().string("Content-Type", "text/plain;charset=UTF-8"))
                .andExpect(content().string("TypeError: x is undefined"));

        assertThat(count("select count(*) from notifications where user_id = 'u-3' and target = 'WEB-153'"))
                .isEqualTo(1);
        // The bug's "created" entry and the result's entry can share a millisecond, so check both.
        getJson("/api/projects/p-web/activity?limit=2")
                .andExpect(jsonPath("$[*].detail", hasItem("as failed on retest (WEB-153)")))
                .andExpect(jsonPath("$[*].detail", hasItem("“Saved card fails on Safari”")));
    }

    @Test
    void rejectsBadEvidenceAndMissingNotes() throws Exception {
        mvc.perform(multipart("/api/test-cases/tc-311/results").with(signedIn()).with(csrf())
                        .file(new MockMultipartFile("files", "drawing.svg", "image/svg+xml", "<svg/>".getBytes()))
                        .file(resultPart("""
                                {"status": "failed", "notes": "  ",
                                 "links": [{"url": "javascript:alert(1)"}]}""")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.notes").value("Describe what happened instead of the expected result."))
                .andExpect(jsonPath("$.errors['files.0']")
                        .value("drawing.svg can’t be attached. Use an image, video, PDF or text log."))
                .andExpect(jsonPath("$.errors['links.0.url']").value("Only http and https links can be added."));

        String sevenLinks = "[" + "{\"url\": \"https://example.com/a\"},".repeat(6) + "{\"url\": \"https://example.com/b\"}]";
        postJson("/api/test-cases/tc-311/results", "{\"status\": \"passed\", \"links\": " + sevenLinks + "}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.evidence").value("A result can have up to 6 evidence items."));
        assertThat(count("select count(*) from test_results where test_case_id = 'tc-311'")).isEqualTo(1);
    }

    @Test
    void aPassedRetestKeepsTheBugAndCanCloseIt() throws Exception {
        postJson("/api/test-cases/tc-88/results", "{\"status\": \"passed\", \"closeBug\": true}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.result.retestOfResultId").value("r-22"))
                .andExpect(jsonPath("$.result.bugTaskId").value("t-p63"))
                .andExpect(jsonPath("$.bugTask.status").value("done"));
        getJson("/api/projects/p-pay/activity?limit=2")
                .andExpect(jsonPath("$[*].detail", hasItem("as passed on retest (PAY-63)")));
    }

    @Test
    void linkingAnExistingBugCanReopenIt() throws Exception {
        postJson("/api/test-cases/tc-311/results", """
                {"status": "failed", "notes": "Still broken", "handoff": {"type": "link", "taskId": "t-142"}}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['handoff.taskId']").value("Choose a bug in this project."));

        postJson("/api/test-cases/tc-311/results", """
                {"status": "failed", "notes": "Still broken", "handoff": {"type": "link", "taskId": "t-127", "reopen": true}}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.result.bugTaskId").value("t-127"))
                .andExpect(jsonPath("$.bugTask.status").value("todo"));
    }

    @Test
    void theNewestResultIsAlwaysTheLastOneRecorded() throws Exception {
        // The previous run is (oddly) in the future: the new one must still come after it.
        jdbc.update("update test_results set executed_at = utc_timestamp(3) + interval 1 hour where id = 'r-4'");
        String executedAt = jdbc.queryForObject(
                "select date_format(executed_at + interval 1000 microsecond, '%Y-%m-%dT%H:%i:%s.%fZ')"
                        + " from test_results where id = 'r-4'", String.class);

        postJson("/api/test-cases/tc-311/results", "{\"status\": \"passed\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.result.retestOfResultId").value("r-4"))
                .andExpect(jsonPath("$.result.bugTaskId").value(nullValue()))
                .andExpect(jsonPath("$.result.executedAt").value(executedAt.substring(0, 23) + "Z"));
    }

    @Test
    void theSummaryCountsEachCasesNewestResult() throws Exception {
        getJson("/api/projects/p-web/qa/summary")
                .andExpect(jsonPath("$.passed").value(5))
                .andExpect(jsonPath("$.failed").value(4))
                .andExpect(jsonPath("$.notRun").value(3));
        postJson("/api/test-cases/tc-311/results", "{\"status\": \"passed\"}").andExpect(status().isCreated());
        getJson("/api/projects/p-web/qa/summary")
                .andExpect(jsonPath("$.passed").value(6))
                .andExpect(jsonPath("$.failed").value(3));
        getJson("/api/projects/p-fld/qa/summary").andExpect(status().isNoContent());
    }

    /** TC-311's updatedAt as the test case list sends it. */
    private String updatedAtOfTc311() throws Exception {
        List<String> found = JsonPath.read(getJson("/api/projects/p-web/test-cases").andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8), "$[?(@.id == 'tc-311')].updatedAt");
        return found.get(0);
    }

    @Test
    void aResultForATestCaseChangedSinceIsRefusedWithTheLatestCase() throws Exception {
        String seen = updatedAtOfTc311();
        postJson("/api/test-cases/tc-311/results", "{\"status\": \"passed\", \"expectedTestCaseUpdatedAt\": \""
                + seen + "\"}").andExpect(status().isCreated());

        // Someone edits the case; a result recorded offline from the old copy arrives.
        patchJson("/api/test-cases/tc-311", "{\"title\": \"Pay with a saved card (3-D Secure)\"}")
                .andExpect(status().isOk());
        int results = count("select count(*) from test_results where test_case_id = 'tc-311'");
        mvc.perform(multipart("/api/test-cases/tc-311/results").with(signedIn()).with(csrf())
                        .file(new MockMultipartFile("files", "screen.png", "image/png", PNG))
                        .file(resultPart("{\"status\": \"failed\", \"notes\": \"Broken\","
                                + " \"expectedTestCaseUpdatedAt\": \"" + seen + "\"}")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("version_conflict"))
                .andExpect(jsonPath("$.current.id").value("tc-311"))
                .andExpect(jsonPath("$.current.title").value("Pay with a saved card (3-D Secure)"))
                .andExpect(jsonPath("$.current.steps", hasSize(3)));
        postJson("/api/test-cases/tc-311/results", "{\"status\": \"passed\", \"expectedTestCaseUpdatedAt\": \""
                + seen + "\"}").andExpect(status().isConflict());
        assertThat(count("select count(*) from test_results where test_case_id = 'tc-311'")).isEqualTo(results);

        // From the latest copy (or without the field), it's recorded; an unreadable one is a 400.
        String latest = updatedAtOfTc311();
        postJson("/api/test-cases/tc-311/results", "{\"status\": \"passed\", \"expectedTestCaseUpdatedAt\": \""
                + latest + "\"}").andExpect(status().isCreated());
        postJson("/api/test-cases/tc-311/results", "{\"status\": \"passed\"}").andExpect(status().isCreated());
        postJson("/api/test-cases/tc-311/results", "{\"status\": \"passed\", \"expectedTestCaseUpdatedAt\": \"soon\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.expectedTestCaseUpdatedAt").exists());
    }

    @Test
    void unknownCasesAndFilesAre404() throws Exception {
        postJson("/api/test-cases/tc-nope/results", "{\"status\": \"passed\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("This test case no longer exists."));
        getJson("/api/evidence/ev-nope/content").andExpect(status().isNotFound());
    }
}
