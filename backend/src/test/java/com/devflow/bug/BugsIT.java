package com.devflow.bug;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

class BugsIT extends ApiIntegrationTest {

    private static final String MARCUS = "u-3";
    private static final String PRIYA = "u-2";

    private static final String NEW_BUG = """
            {"title": " Export button does nothing ", "description": "On the invoices page.",
             "stepsToReproduce": "1. Open Invoices\\n2. Click Export", "expectedResult": "A CSV downloads.",
             "actualResult": "Nothing happens.", "severity": "major", "priority": "high",
             "environment": "staging", "browserDevice": "Chrome 130",
             "relatedTaskId": "t-142",
             "reporterId": "u-5", "key": "WEB-1", "id": "t-mine"}""";

    /** Reported by Alex, then assigned to Marcus by Sofia (the Project Manager). */
    private String createBug() throws Exception {
        String body = postJson("/api/projects/p-web/bugs", NEW_BUG)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String key = JsonPath.read(body, "$.key");
        actAs(MANAGER);
        patchJson("/api/bugs/" + key, "{\"assigneeId\": \"u-3\"}").andExpect(status().isOk());
        actAs(MEMBER);
        return key;
    }

    private ResultActions move(String key, String action, String note) throws Exception {
        return postJson("/api/bugs/" + key + "/transitions",
                "{\"action\": \"" + action + "\", \"note\": \"" + note + "\"}");
    }

    // ---------- Reporting ----------

    @Test
    void reportingABugGeneratesItsKeyAndIgnoresTheClientsReporter() throws Exception {
        int nextNumber = count("select max(task_number) from tasks where project_id = 'p-web'") + 1;
        postJson("/api/projects/p-web/bugs", NEW_BUG)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.key").value("WEB-" + nextNumber))
                .andExpect(jsonPath("$.id", not("t-mine")))
                .andExpect(jsonPath("$.reporterId").value(MEMBER))
                .andExpect(jsonPath("$.title").value("Export button does nothing"))
                .andExpect(jsonPath("$.status").value("open"))
                .andExpect(jsonPath("$.boardStatus").value("todo"))
                .andExpect(jsonPath("$.severity").value("major"))
                .andExpect(jsonPath("$.relatedTask.key").value("WEB-142"))
                .andExpect(jsonPath("$.availableActions", hasSize(0)))
                .andExpect(jsonPath("$.canEdit").value(true));
        postJson("/api/projects/p-web/bugs", NEW_BUG)
                .andExpect(jsonPath("$.key").value("WEB-" + (nextNumber + 1)));

        // The bug is a task on the board, and its history starts with the report.
        getJson("/api/projects/p-web/tasks")
                .andExpect(jsonPath("$[?(@.key == 'WEB-" + nextNumber + "')].type", contains("bug")));
        getJson("/api/bugs/web-" + nextNumber + "/history")
                .andExpect(jsonPath("$[0].type").value("created"))
                .andExpect(jsonPath("$[0].actorId").value(MEMBER));
    }

    @Test
    void theFormIsValidated() throws Exception {
        postJson("/api/projects/p-web/bugs", """
                {"title": "No", "stepsToReproduce": " ", "severity": "huge", "priority": "high",
                 "environment": "moon", "relatedTaskId": "t-p61", "assigneeId": "u-9"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.title").value("Use at least 3 characters."))
                .andExpect(jsonPath("$.errors.stepsToReproduce").value("List the steps that make the bug happen."))
                .andExpect(jsonPath("$.errors.expectedResult").value("Describe what should happen."))
                .andExpect(jsonPath("$.errors.actualResult").value("Describe what happens instead."))
                .andExpect(jsonPath("$.errors.severity").value("Choose a severity."))
                .andExpect(jsonPath("$.errors.environment").value("Choose an environment."))
                .andExpect(jsonPath("$.errors.assigneeId").value("Choose someone on this project."))
                .andExpect(jsonPath("$.errors.relatedTaskId").value("Choose another task in this project."));
        assertThat(count("select count(*) from tasks where title = 'No'")).isZero();
    }

    @Test
    void viewersAndOutsidersCantReportOrChangeBugs() throws Exception {
        actAs(VIEWER);
        postJson("/api/projects/p-web/bugs", NEW_BUG).andExpect(status().isForbidden());
        patchJson("/api/bugs/WEB-145", "{\"severity\": \"minor\"}").andExpect(status().isForbidden());
        move("WEB-145", "triage", "").andExpect(status().isForbidden());
        getJson("/api/bugs/WEB-145")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableActions", hasSize(0)))
                .andExpect(jsonPath("$.canEdit").value(false));

        actAs(PRIYA); // a member, but not of Field Service
        postJson("/api/projects/p-fld/bugs", NEW_BUG.replace("\"assigneeId\": \"u-3\",", "")
                .replace("\"relatedTaskId\": \"t-142\",", ""))
                .andExpect(status().isForbidden());

        actAs(null);
        getJson("/api/bugs?projectId=p-web").andExpect(status().isUnauthorized());
    }

    // ---------- The list ----------

    @Test
    void theListIsScopedFilteredSortedAndPaged() throws Exception {
        getJson("/api/bugs?projectId=p-web")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].projectId", everyItem(is("p-web"))))
                .andExpect(jsonPath("$.totalItems").value(4))
                .andExpect(jsonPath("$.counts.total").value(4))
                .andExpect(jsonPath("$.counts.open").value(2)) // WEB-145 open, WEB-131 triaged
                .andExpect(jsonPath("$.counts.inProgress").value(1))
                .andExpect(jsonPath("$.counts.resolved").value(1));
        getJson("/api/bugs?projectId=all")
                .andExpect(jsonPath("$.totalItems").value(6))
                .andExpect(jsonPath("$.items[*].projectId", hasItem("p-pay")));

        getJson("/api/bugs?projectId=p-web&status=triaged")
                .andExpect(jsonPath("$.items[*].key", contains("WEB-131")))
                .andExpect(jsonPath("$.counts.total").value(4)); // the cards ignore the filters
        getJson("/api/bugs?projectId=all&severity=critical&sort=updated")
                .andExpect(jsonPath("$.items[*].key", contains("PAY-61", "WEB-145", "WEB-127")));
        getJson("/api/bugs?projectId=p-web&priority=high")
                .andExpect(jsonPath("$.items[*].key", contains("WEB-147", "WEB-131")));
        getJson("/api/bugs?projectId=p-web&assigneeId=u-3&sort=oldest")
                .andExpect(jsonPath("$.items[*].key", contains("WEB-127", "WEB-147")));
        getJson("/api/bugs?projectId=p-web&assigneeId=unassigned").andExpect(jsonPath("$.totalItems").value(0));
        mvc.perform(get("/api/bugs").param("projectId", "p-web").param("q", "  AUTOCOMPLETE ").with(signedIn()))
                .andExpect(jsonPath("$.items[*].key", contains("WEB-147")));
        mvc.perform(get("/api/bugs").param("projectId", "all").param("q", "100%_").with(signedIn()))
                .andExpect(jsonPath("$.totalItems").value(0));
        getJson("/api/bugs?projectId=all&sort=severity")
                .andExpect(jsonPath("$.items[0].severity").value("critical"))
                .andExpect(jsonPath("$.items[5].severity").value("major"));

        getJson("/api/bugs?projectId=all&size=4&page=1")
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.totalPages").value(2));

        getJson("/api/bugs?projectId=p-web&sort=random&status=done")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.sort", notNullValue()))
                .andExpect(jsonPath("$.errors.status", notNullValue()));
        getJson("/api/bugs").andExpect(status().isBadRequest());
        getJson("/api/bugs?projectId=p-nope").andExpect(status().isNotFound());
    }

    // ---------- The workflow ----------

    @Test
    void aBugGoesThroughTriageFixQaAndClosing() throws Exception {
        String key = createBug(); // reported by Alex, assigned to Marcus

        move(key, "start", "").andExpect(status().isConflict()); // not triaged yet
        move(key, "triage", "").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(
                        "Only the project’s Project Manager, Team Lead or Tech Lead, managers and admins can triage bugs."));
        actAs(MANAGER);
        move(key, "triage", "Customers can't export: this sprint.").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("triaged"));

        actAs(MEMBER);
        move(key, "start", "").andExpect(status().isForbidden());
        actAs(MARCUS);
        move(key, "start", "").andExpect(jsonPath("$.status").value("in_progress"))
                .andExpect(jsonPath("$.boardStatus").value("in_progress"));
        move(key, "submit_for_qa", " ").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.note").value("Describe the fix, so QA knows what to test."));
        move(key, "submit_for_qa", "The button now calls the export API.")
                .andExpect(jsonPath("$.status").value("ready_for_qa"))
                .andExpect(jsonPath("$.boardStatus").value("qa"));
        move(key, "start_qa", "").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("You worked on this fix, so someone else has to test it."));

        actAs(PRIYA);
        move(key, "start_qa", "").andExpect(jsonPath("$.status").value("qa_testing"))
                .andExpect(jsonPath("$.qaTesterId").value(PRIYA));
        move(key, "fail_qa", "").andExpect(status().isBadRequest());
        move(key, "fail_qa", "Export works but the file is empty.")
                .andExpect(jsonPath("$.status").value("in_progress"))
                .andExpect(jsonPath("$.qaTesterId").doesNotExist());

        actAs(MARCUS);
        move(key, "submit_for_qa", "The CSV now has the rows.");
        actAs(PRIYA);
        move(key, "start_qa", "");
        move(key, "pass_qa", "Exported 3 invoices; all rows present.")
                .andExpect(jsonPath("$.status").value("verified"))
                .andExpect(jsonPath("$.boardStatus").value("done"));

        actAs(MARCUS);
        move(key, "close", "").andExpect(status().isForbidden());
        actAs(MEMBER); // the reporter
        move(key, "close", "").andExpect(jsonPath("$.status").value("closed"))
                .andExpect(jsonPath("$.closedAt", notNullValue()))
                .andExpect(jsonPath("$.canEdit").value(false));
        patchJson("/api/bugs/" + key, "{\"severity\": \"minor\"}").andExpect(status().isConflict());

        move(key, "reopen", "").andExpect(status().isBadRequest());
        move(key, "reopen", "Empty files again since today's release.")
                .andExpect(jsonPath("$.status").value("open"))
                .andExpect(jsonPath("$.reopenCount").value(1))
                .andExpect(jsonPath("$.closedAt").doesNotExist());

        getJson("/api/bugs/" + key + "/history")
                // reported, assigned (no status change), then each step
                .andExpect(jsonPath("$[*].toStatus", contains("open", null, "triaged", "in_progress", "ready_for_qa",
                        "qa_testing", "in_progress", "ready_for_qa", "qa_testing", "verified", "closed", "open")))
                .andExpect(jsonPath("$[1].summary").value("changed the assignee"))
                .andExpect(jsonPath("$[6].note").value("Export works but the file is empty."))
                .andExpect(jsonPath("$[6].actorId").value(PRIYA));
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].detail").value("to Open"));
    }

    @Test
    void whoeverWorkedOnAFixCantVerifyItEvenAfterReassigning() throws Exception {
        String selfMade = "You worked on this fix, so someone else has to test it.";
        // Priya (QA Engineer) reports a bug, takes it, fixes it and sends it to QA...
        actAs(PRIYA);
        String body = postJson("/api/projects/p-web/bugs", NEW_BUG.replace("\"relatedTaskId\": \"t-142\",",
                "\"relatedTaskId\": \"t-142\", \"assigneeId\": \"u-2\",")).andReturn().getResponse().getContentAsString();
        String key = JsonPath.read(body, "$.key");
        actAs(ADMIN);
        move(key, "triage", "").andExpect(status().isOk());
        actAs(PRIYA);
        move(key, "start", "").andExpect(status().isOk());
        move(key, "submit_for_qa", "Fixed it.").andExpect(status().isOk());
        // ...then gives the bug up: she still can't test her own fix.
        patchJson("/api/bugs/" + key, "{\"assigneeId\": null}").andExpect(status().isOk());
        move(key, "start_qa", "").andExpect(status().isForbidden()).andExpect(jsonPath("$.detail").value(selfMade));
        getJson("/api/bugs/" + key).andExpect(jsonPath("$.availableActions", not(hasItem("start_qa"))));

        // Daniel (Tech Lead) fixes another one himself and hands it to Alex: same.
        actAs(ADMIN);
        String other = JsonPath.read(postJson("/api/projects/p-web/bugs", NEW_BUG.replace("\"relatedTaskId\": \"t-142\",",
                "\"relatedTaskId\": \"t-142\", \"assigneeId\": \"u-5\",")).andReturn().getResponse().getContentAsString(), "$.key");
        move(other, "triage", "");
        move(other, "start", "");
        move(other, "submit_for_qa", "Fixed.");
        patchJson("/api/bugs/" + other, "{\"assigneeId\": \"u-1\"}").andExpect(status().isOk());
        move(other, "start_qa", "").andExpect(status().isForbidden()).andExpect(jsonPath("$.detail").value(selfMade));

        // Someone who didn't work on it can.
        actAs(PRIYA);
        move(other, "start_qa", "").andExpect(status().isOk());
        move(other, "pass_qa", "Checked.").andExpect(jsonPath("$.status").value("verified"));
    }

    @Test
    void aStepIsRefusedWhenTheBugMovedInTheMeantime() throws Exception {
        actAs(MANAGER);
        postJson("/api/bugs/WEB-145/transitions", "{\"action\": \"triage\", \"expectedStatus\": \"triaged\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("version_conflict"))
                .andExpect(jsonPath("$.current.key").value("WEB-145"))
                .andExpect(jsonPath("$.current.status").value("open"))
                .andExpect(jsonPath("$.current.version").value(0));
        postJson("/api/bugs/WEB-145/transitions", "{\"action\": \"fly\"}").andExpect(status().isBadRequest());
        postJson("/api/bugs/WEB-145/transitions", "{\"action\": \"triage\", \"expectedStatus\": \"open\"}")
                .andExpect(status().isOk());
    }

    @Test
    void closedBugsCanOnlyBeReopenedFor90Days() throws Exception {
        jdbc.update("update bug_details set closed_at = utc_timestamp(3) - interval 91 day where task_id = 't-127'");
        move("WEB-127", "reopen", "Back again").andExpect(status().isConflict());
    }

    @Test
    void theStepsNotifyThePeopleWaitingOnThem() throws Exception {
        String key = createBug();
        actAs(MANAGER);
        move(key, "triage", "");
        actAs(MARCUS);
        move(key, "start", "");
        move(key, "submit_for_qa", "Fixed the handler.");

        actAs(MEMBER); // the reporter
        String readyForQa = "$[?(@.message == 'marked a fix ready for QA:')]";
        getJson("/api/notifications")
                .andExpect(jsonPath(readyForQa + ".type", contains("bug_status")))
                .andExpect(jsonPath(readyForQa + ".target", contains(key)))
                .andExpect(jsonPath(readyForQa + ".excerpt", contains("Fixed the handler.")))
                .andExpect(jsonPath(readyForQa + ".subject.type", contains("bug")))
                .andExpect(jsonPath("$[?(@.message == 'started work on')].target", contains(key)));
    }

    // ---------- Versions (Android: If-Match on changes made offline) ----------

    private ResultActions patchIfMatch(String key, String ifMatch, String json) throws Exception {
        return mvc.perform(patch("/api/bugs/" + key).with(signedIn()).with(csrf()).header("If-Match", ifMatch)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions moveIfMatch(String key, String ifMatch, String action) throws Exception {
        return mvc.perform(post("/api/bugs/" + key + "/transitions").with(signedIn()).with(csrf())
                .header("If-Match", ifMatch).contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\": \"" + action + "\", \"note\": \"\"}"));
    }

    private long version(String taskId) {
        Long version = jdbc.queryForObject("select version from tasks where id = ?", Long.class, taskId);
        return version == null ? -1 : version;
    }

    @Test
    void aBugHasItsTasksVersionWhichEverySavedChangeRaises() throws Exception {
        getJson("/api/bugs/WEB-145").andExpect(jsonPath("$.version").value(0));
        getJson("/api/bugs?projectId=p-web&size=50")
                .andExpect(jsonPath("$.items[?(@.key == 'WEB-145')].version", contains(0)));

        patchJson("/api/bugs/WEB-145", "{\"severity\": \"minor\"}").andExpect(jsonPath("$.version").value(1));
        mvc.perform(multipart("/api/bugs/WEB-145/attachments").with(signedIn()).with(csrf())
                        .file(new MockMultipartFile("files", "console.log", "text/plain",
                                "TypeError".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.version").value(2));
        actAs(MANAGER);
        move("WEB-145", "triage", "").andExpect(jsonPath("$.version").value(3));
        assertThat(version("t-145")).isEqualTo(3);
        getJson("/api/tasks/t-145").andExpect(jsonPath("$.version").value(3));
    }

    @Test
    void aChangeMadeFromAnOutdatedBugIsRefusedWithTheLatestOne() throws Exception {
        patchIfMatch("WEB-145", "\"0\"", "{\"severity\": \"minor\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1));

        // A second device still has version 0.
        patchIfMatch("WEB-145", "\"0\"", "{\"browserDevice\": \"Firefox 132 (offline)\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("version_conflict"))
                .andExpect(jsonPath("$.current.key").value("WEB-145"))
                .andExpect(jsonPath("$.current.version").value(1))
                .andExpect(jsonPath("$.current.severity").value("minor"))
                .andExpect(jsonPath("$.current.canEdit").value(true));
        assertThat(count("select count(*) from bug_details where browser_device = 'Firefox 132 (offline)'")).isZero();
        assertThat(version("t-145")).isEqualTo(1);

        // From the latest version (or any, with "*"), it goes through.
        patchIfMatch("WEB-145", "W/\"1\"", "{\"browserDevice\": \"Firefox 132 (offline)\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2));
        patchIfMatch("WEB-145", "*", "{\"severity\": \"major\"}").andExpect(jsonPath("$.version").value(3));
        patchIfMatch("WEB-145", "\"abc\"", "{\"severity\": \"minor\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['If-Match']").exists());

        // Workflow steps too.
        actAs(MANAGER);
        moveIfMatch("WEB-145", "\"1\"", "triage")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("version_conflict"))
                .andExpect(jsonPath("$.current.status").value("open"))
                .andExpect(jsonPath("$.current.version").value(3));
        moveIfMatch("WEB-145", "\"3\"", "triage")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("triaged"))
                .andExpect(jsonPath("$.version").value(4));
    }

    @Test
    void someoneWhoCantChangeTheBugIsRefusedBeforeTheVersionIsCompared() throws Exception {
        actAs(VIEWER);
        patchIfMatch("WEB-145", "\"7\"", "{\"severity\": \"minor\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$", not(hasKey("current"))));
        moveIfMatch("WEB-145", "\"7\"", "triage")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$", not(hasKey("current"))));
    }

    @Test
    void aMemberWhoMayNotTakeTheStepGetsTheRefusalBeforeAnyConflict() throws Exception {
        // Alex sees Customer Portal's bugs and works there, but triaging is for its leads.
        getJson("/api/bugs/WEB-145").andExpect(status().isOk());
        moveIfMatch("WEB-145", "\"7\"", "triage")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("forbidden"))
                .andExpect(jsonPath("$", not(hasKey("current"))));
        postJson("/api/bugs/WEB-145/transitions", "{\"action\": \"triage\", \"expectedStatus\": \"triaged\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$", not(hasKey("current"))));
        assertThat(version("t-145")).isZero();
    }

    // ---------- The board and the task form can't go around the workflow ----------

    @Test
    void bugsCantBeMovedOrRetypedAsTasks() throws Exception {
        patchJson("/api/tasks/t-145", "{\"status\": \"done\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.status").value("WEB-145 is a bug: move it through the bug workflow in Issues & Bugs."));
        patchJson("/api/tasks/t-145", "{\"type\": \"story\"}").andExpect(status().isBadRequest());
        patchJson("/api/tasks/t-142", "{\"type\": \"bug\"}").andExpect(status().isBadRequest());
        patchJson("/api/tasks/t-145", "{\"priority\": \"high\"}").andExpect(status().isOk());

        postJson("/api/projects/p-web/tasks", """
                {"title": "Done already", "type": "bug", "status": "done", "priority": "low"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.status", notNullValue()));
        String body = postJson("/api/projects/p-web/tasks", """
                {"title": "Reported from the board", "type": "bug", "status": "todo", "priority": "high"}""")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        getJson("/api/bugs/" + JsonPath.read(body, "$.key"))
                .andExpect(jsonPath("$.status").value("open"))
                .andExpect(jsonPath("$.severity").value("major"));
    }

    // ---------- Editing and attachments ----------

    @Test
    void editingRecordsWhatChanged() throws Exception {
        patchJson("/api/bugs/WEB-145", "{\"severity\": \"minor\", \"browserDevice\": \"Safari 18.1\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.severity").value("minor"));
        getJson("/api/bugs/WEB-145/history")
                .andExpect(jsonPath("$[-1:].summary", contains("changed the severity, browser/device")));
        // Text that is there can't be removed; old bugs without steps can stay without them.
        patchJson("/api/bugs/WEB-145", "{\"stepsToReproduce\": \"\"}").andExpect(status().isBadRequest());
        patchJson("/api/bugs/WEB-127", "{\"title\": \"Password reset link expires too early\"}")
                .andExpect(status().isConflict()); // closed
        patchJson("/api/bugs/PAY-63", "{\"description\": \"Rounding\"}").andExpect(status().isOk());
        getJson("/api/bugs/WEB-999").andExpect(status().isNotFound());
        getJson("/api/bugs/WEB-142").andExpect(status().isNotFound()); // a story, not a bug
    }

    @Test
    void filesCanBeAttachedAndDownloadedSafely() throws Exception {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G'};
        String body = mvc.perform(multipart("/api/bugs/WEB-145/attachments").with(signedIn()).with(csrf())
                        .file(new MockMultipartFile("files", "C:\\shots\\picker.png", "text/html", png))
                        .file(new MockMultipartFile("files", "console.log", "text/plain",
                                "TypeError".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.attachments[*].name", contains("picker.png", "console.log")))
                .andExpect(jsonPath("$.attachments[0].contentType").value("image/png"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.attachments[0].id");
        mvc.perform(get("/api/bug-attachments/" + id + "/content").with(signedIn()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().exists("Content-Security-Policy"));

        mvc.perform(multipart("/api/bugs/WEB-145/attachments").with(signedIn()).with(csrf())
                        .file(new MockMultipartFile("files", "run.exe", "image/png", png)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.0']").value("run.exe can’t be attached. Use an image, video, PDF or text log."));
        mvc.perform(multipart("/api/bugs/WEB-145/attachments").with(signedIn()).with(csrf()))
                .andExpect(status().isBadRequest());

        actAs(VIEWER);
        mvc.perform(multipart("/api/bugs/WEB-145/attachments").with(signedIn()).with(csrf())
                        .file(new MockMultipartFile("files", "a.png", "image/png", png)))
                .andExpect(status().isForbidden());
        assertThat(count("select count(*) from bug_attachments where task_id = 't-145'")).isEqualTo(2);
    }

    // ---------- QA Center ----------

    @Test
    void aBugFromAFailedTestStartsWithTheTestsSteps() throws Exception {
        actAs(PRIYA); // QA Engineer
        String body = postJson("/api/test-cases/tc-311/results", """
                {"status": "failed", "notes": "Pay now stays disabled",
                 "handoff": {"type": "create", "title": "Saved card fails", "priority": "critical"}}""")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String key = JsonPath.read(body, "$.bugTask.key");
        getJson("/api/bugs/" + key)
                .andExpect(jsonPath("$.status").value("open"))
                .andExpect(jsonPath("$.severity").value("critical"))
                .andExpect(jsonPath("$.stepsToReproduce", notNullValue()))
                .andExpect(jsonPath("$.actualResult").value("Pay now stays disabled"));
        getJson("/api/tasks/" + JsonPath.read(body, "$.bugTask.id") + "/test-results")
                .andExpect(jsonPath("$[0].testCaseKey").value("TC-311"))
                .andExpect(jsonPath("$[0].result.status").value("failed"));
    }

    @Test
    void aPassingRetestOnlyVerifiesAFixThatIsReadyForQa() throws Exception {
        jdbc.update("update bug_details set status = 'in_progress' where task_id = 't-p63'");
        actAs(PRIYA); // QA Engineer of Payments API
        postJson("/api/test-cases/tc-88/results", "{\"status\": \"passed\", \"closeBug\": true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.closeBug").value("PAY-63 isn’t ready for QA yet (it’s in progress), so it can’t be verified."));

        jdbc.update("update bug_details set status = 'ready_for_qa' where task_id = 't-p63'");
        actAs(MARCUS); // the assignee, a Backend Developer: doesn't run tests at all
        postJson("/api/test-cases/tc-88/results", "{\"status\": \"passed\", \"closeBug\": true}")
                .andExpect(status().isForbidden());
        actAs(ADMIN); // Tech Lead: may verify, but not a fix assigned to himself
        jdbc.update("update tasks set assignee_id = 'u-5' where id = 't-p63'");
        postJson("/api/test-cases/tc-88/results", "{\"status\": \"passed\", \"closeBug\": true}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("You worked on this fix, so someone else has to test it."));
        jdbc.update("update tasks set assignee_id = 'u-3' where id = 't-p63'");

        actAs(PRIYA);
        postJson("/api/test-cases/tc-88/results", "{\"status\": \"passed\", \"closeBug\": true}")
                .andExpect(status().isCreated());
        getJson("/api/bugs/PAY-63/history")
                .andExpect(jsonPath("$[-2:].toStatus", contains("qa_testing", "verified")))
                .andExpect(jsonPath("$[-1:].note", contains("Retest of TC-88 passed.")));
        getJson("/api/tasks/t-p63/test-results").andExpect(jsonPath("$", hasSize(2)));
    }
}
