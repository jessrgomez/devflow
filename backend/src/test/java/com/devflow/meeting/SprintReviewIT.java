package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Sprint Review. Demo data: Customer Portal's Sprint 14 (s-web-14) holds most of its tasks and bugs, and
 * the QA Center's checkout and invoice test cases are linked to two of them; Payments API has Sprint 6
 * (s-pay-6). Here Sofia (u-4, a manager, who may plan releases) makes "Sprint review prep"
 * (mtg-web-review) a Sprint Review of Sprint 14. Alex (u-1) is a member: he may record assessments
 * (he may schedule meetings) but not approve them (he can't plan releases).
 */
class SprintReviewIT extends ApiIntegrationTest {

    private static final String REVIEW = "/api/meetings/mtg-web-review/sprint-review";

    @BeforeEach
    void makeItASprintReview() throws Exception {
        actAs(MANAGER);
        patchJson("/api/meetings/mtg-web-review", "{\"meetingType\": \"sprint_review\", \"sprintId\": \"s-web-14\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meetingType").value("sprint_review"))
                .andExpect(jsonPath("$.sprintId").value("s-web-14"));
        actAs(MEMBER);
    }

    @Test
    void countsExactlyTheSprintsOwnTasksByTheirStatus() throws Exception {
        int total = count("select count(*) from tasks where sprint_id = 's-web-14'");
        int done = count("select count(*) from tasks where sprint_id = 's-web-14' and status = 'done'");
        int working = count("select count(*) from tasks where sprint_id = 's-web-14'"
                + " and status in ('in_progress', 'in_review', 'qa')");
        int toDo = count("select count(*) from tasks where sprint_id = 's-web-14' and status = 'todo'");
        assertThat(total).isGreaterThan(done).isPositive();
        // A task of the project outside the sprint isn't counted.
        jdbc.update("insert into tasks (id, project_id, task_number, task_key, title, type, status, priority,"
                + " created_at, updated_at) values ('t-out', 'p-web', 9001, 'WEB-9001', 'Backlog item', 'task', 'done',"
                + " 'low', utc_timestamp(3), utc_timestamp(3))");
        List<String> doneKeys = jdbc.queryForList("select task_key from tasks where sprint_id = 's-web-14'"
                + " and status = 'done' order by task_number", String.class);
        getJson(REVIEW).andExpect(status().isOk())
                .andExpect(jsonPath("$.sprint.name").value("Sprint 14"))
                .andExpect(jsonPath("$.sprint.ended").value(false))
                .andExpect(jsonPath("$.progress.total").value(total))
                .andExpect(jsonPath("$.progress.done").value(done))
                .andExpect(jsonPath("$.progress.inProgress").value(working))
                .andExpect(jsonPath("$.progress.pending").value(toDo))
                .andExpect(jsonPath("$.progress.blocked").value(0))
                .andExpect(jsonPath("$.completed[*].key", contains(doneKeys.toArray())))
                .andExpect(jsonPath("$.pending", hasSize(total - done)))
                .andExpect(jsonPath("$.bugsHidden").value(false))
                .andExpect(jsonPath("$.qaHidden").value(false))
                .andExpect(jsonPath("$.canAssess").value(true))
                .andExpect(jsonPath("$.canApprove").value(false));
    }

    @Test
    void theQaSummaryComesFromTheQaCenterAndNeverCountsTestsNotRun() throws Exception {
        // Independently: the cases linked to the sprint's tasks, and each one's newest result.
        List<String> caseIds = jdbc.queryForList("select c.id from test_cases c join tasks t on t.id = c.task_id"
                + " where t.sprint_id = 's-web-14' and c.project_id = 'p-web'", String.class);
        Map<String, String> newest = new HashMap<>();
        jdbc.query("select test_case_id, status from test_results order by executed_at desc, id desc", row -> {
            if (caseIds.contains(row.getString("test_case_id"))) {
                newest.putIfAbsent(row.getString("test_case_id"), row.getString("status"));
            }
        });
        // A case with no result yet: counted as not executed, never as passed or failed.
        jdbc.update("insert into test_cases (id, project_id, case_number, case_key, suite, title, priority, task_id,"
                + " created_by_id, created_at, updated_at) values ('tc-new', 'p-web', 999, 'TC-999', 'Checkout',"
                + " 'Not run yet', 'low', 't-136', 'u-2', utc_timestamp(3), utc_timestamp(3))");
        int cases = caseIds.size() + 1;
        int executed = newest.size();
        long passed = newest.values().stream().filter("passed"::equals).count();
        long failed = newest.values().stream().filter("failed"::equals).count();
        long blocked = newest.values().stream().filter("blocked"::equals).count();
        Set<String> defects = new LinkedHashSet<>(jdbc.queryForList("select distinct r.bug_task_id from test_results r"
                + " join tasks b on b.id = r.bug_task_id and b.type = 'bug' where r.test_case_id in ('"
                + String.join("', '", caseIds) + "')", String.class));
        defects.addAll(jdbc.queryForList("select d.task_id from bug_details d join tasks t on t.id = d.related_task_id"
                + " where t.sprint_id = 's-web-14'", String.class));
        assertThat(executed).isPositive();

        getJson(REVIEW).andExpect(status().isOk())
                .andExpect(jsonPath("$.qa.testCases").value(cases))
                .andExpect(jsonPath("$.qa.executed").value(executed))
                .andExpect(jsonPath("$.qa.notExecuted").value(cases - executed))
                .andExpect(jsonPath("$.qa.passed").value((int) passed))
                .andExpect(jsonPath("$.qa.failed").value((int) failed))
                .andExpect(jsonPath("$.qa.blocked").value((int) blocked))
                .andExpect(jsonPath("$.qa.passRate").value(Math.round(passed * 100f / executed)))
                .andExpect(jsonPath("$.qa.defects").value(defects.size()))
                .andExpect(jsonPath("$.blockers.qaFailures", hasSize((int) (failed + blocked))));
    }

    @Test
    void bugsAndQaStayHiddenFromPeopleWhoDontSeeThem() throws Exception {
        int withoutBugs = count("select count(*) from tasks where sprint_id = 's-web-14' and type <> 'bug'");
        jdbc.update("update project_members set restrictions = 'bugs.view' where project_id = 'p-web' and user_id = 'u-1'");
        getJson(REVIEW).andExpect(status().isOk())
                .andExpect(jsonPath("$.bugsHidden").value(true))
                .andExpect(jsonPath("$.progress.total").value(withoutBugs))
                .andExpect(jsonPath("$.pending[?(@.type == 'bug')]").isEmpty())
                .andExpect(jsonPath("$.blockers.outstandingBugs").isEmpty())
                .andExpect(jsonPath("$.qa.defects").doesNotExist());
        jdbc.update("update project_members set restrictions = 'qa.view' where project_id = 'p-web' and user_id = 'u-1'");
        getJson(REVIEW).andExpect(status().isOk())
                .andExpect(jsonPath("$.qaHidden").value(true))
                .andExpect(jsonPath("$.qa").doesNotExist())
                .andExpect(jsonPath("$.blockers.qaFailures").isEmpty())
                .andExpect(jsonPath("$.blockers.outstandingBugs").isNotEmpty());
    }

    @Test
    void aStandupBlockerMarksASprintTaskBlockedAndItsReasonShowsToWhoSeesThatStandup() throws Exception {
        jdbc.update("update meetings set meeting_type = 'standup' where id = 'mtg-web-standup'");
        String day = JsonPath.read(getJson("/api/meetings/mtg-web-standup/standup").andReturn().getResponse()
                .getContentAsString(), "$.date");
        postJson("/api/meetings/mtg-web-standup/standup/" + day + "/blockers",
                "{\"description\": \"Waiting on the invoices API\", \"taskId\": \"t-142\"}").andExpect(status().isOk());
        getJson(REVIEW).andExpect(jsonPath("$.progress.blocked").value(1))
                .andExpect(jsonPath("$.blockers.blockedTasks[*].key", contains("WEB-142")))
                .andExpect(jsonPath("$.pending[?(@.key == 'WEB-142')].delayReason",
                        contains("Waiting on the invoices API")));
        // Marcus: not invited to the standup any more, and may not schedule meetings: blocked, but no reason.
        jdbc.update("update meetings set all_members = false where id = 'mtg-web-standup'");
        jdbc.update("insert into meeting_attendees (meeting_id, position, user_id) values ('mtg-web-standup', 0, 'u-1')");
        jdbc.update("update project_members set restrictions = 'meetings.manage' where project_id = 'p-web'"
                + " and user_id = 'u-3'");
        actAs("u-3");
        getJson(REVIEW).andExpect(jsonPath("$.progress.blocked").value(1))
                .andExpect(jsonPath("$.pending[?(@.key == 'WEB-142')].delayReason", contains((Object) null)));
    }

    @Test
    void assessmentsAreRecordedByPeopleKeptAsHistoryAndApprovedWithoutTouchingReleases() throws Exception {
        String releasesBefore = jdbc.queryForList("select * from releases").toString()
                + jdbc.queryForList("select * from deployments");
        postJson(REVIEW + "/assessments", "{\"result\": \"ready_with_known_issues\", \"justification\": \"x\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.concerns").exists());
        postJson(REVIEW + "/assessments", "{\"result\": \"shipped\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.result").exists())
                .andExpect(jsonPath("$.errors.justification").exists());
        postJson(REVIEW + "/assessments", "{\"result\": \"not_ready\", \"justification\": \"WEB-145 is still open\","
                + " \"qaNotes\": \"TC-331 fails on Safari\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.assessments", hasSize(1)))
                .andExpect(jsonPath("$.assessments[0].current").value(true))
                .andExpect(jsonPath("$.assessments[0].assessedBy").value(MEMBER))
                .andExpect(jsonPath("$.assessments[0].sprintId").value("s-web-14"));
        String first = jdbc.queryForObject("select id from sprint_review_assessments", String.class);
        assertThat(count("select count(*) from notifications where type = 'meeting_action' and user_id = 'u-4'"))
                .isEqualTo(1);
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("assessed release readiness in"))
                .andExpect(jsonPath("$[0].detail").value("Sprint 14: Not Ready"));
        postJson(REVIEW + "/assessments", "{\"result\": \"ready\", \"justification\": \"All fixed and verified\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assessments[*].result", contains("ready", "not_ready")))
                .andExpect(jsonPath("$.assessments[*].current", contains(true, false)));
        String newest = jdbc.queryForObject("select id from sprint_review_assessments where result = 'ready'",
                String.class);

        // Alex can't plan releases: no approving. Sofia approves the newest only, once.
        postJson(REVIEW + "/assessments/" + newest + "/approve", "{}").andExpect(status().isForbidden());
        actAs(MANAGER);
        postJson(REVIEW + "/assessments/" + first + "/approve", "{}").andExpect(status().isConflict());
        postJson(REVIEW + "/assessments/" + newest + "/approve", "{\"notes\": \"Go\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.assessments[0].approvedBy").value(MANAGER))
                .andExpect(jsonPath("$.assessments[0].approvalNotes").value("Go"));
        postJson(REVIEW + "/assessments/" + newest + "/approve", "{}").andExpect(status().isConflict());
        postJson(REVIEW + "/assessments/sra-nope/approve", "{}").andExpect(status().isNotFound());
        // Ready, approved: no release or deployment changed.
        assertThat(jdbc.queryForList("select * from releases").toString()
                + jdbc.queryForList("select * from deployments")).isEqualTo(releasesBefore);

        actAs(VIEWER);
        getJson(REVIEW).andExpect(status().isOk()).andExpect(jsonPath("$.canAssess").value(false));
        postJson(REVIEW + "/assessments", "{\"result\": \"ready\", \"justification\": \"x\"}")
                .andExpect(status().isForbidden());
    }

    @Test
    void theFiguresFollowTheTasksAndTheNewestTestResults() throws Exception {
        String before = getJson(REVIEW).andReturn().getResponse().getContentAsString();
        int total = JsonPath.read(before, "$.progress.total");
        int done = JsonPath.read(before, "$.progress.done");
        int passed = JsonPath.read(before, "$.qa.passed");
        int failed = JsonPath.read(before, "$.qa.failed");
        // A task finished, and one moved out of the sprint (WEB-150 is to do, WEB-138 in review).
        jdbc.update("update tasks set status = 'done' where id = 't-150'");
        jdbc.update("update tasks set sprint_id = null where id = 't-138'");
        // A passing test of the sprint fails again: its newest result counts.
        String passingCase = jdbc.queryForObject("select r.test_case_id from test_results r join test_cases c"
                + " on c.id = r.test_case_id join tasks t on t.id = c.task_id where t.sprint_id = 's-web-14'"
                + " and r.status = 'passed' and r.executed_at = (select max(executed_at) from test_results"
                + " where test_case_id = r.test_case_id) limit 1", String.class);
        jdbc.update("insert into test_results (id, test_case_id, project_id, status, executed_by_id, executed_at) values"
                + " ('r-new', ?, 'p-web', 'failed', 'u-2', utc_timestamp(3) + interval 1 second)", passingCase);
        getJson(REVIEW).andExpect(jsonPath("$.progress.total").value(total - 1))
                .andExpect(jsonPath("$.progress.done").value(done + 1))
                .andExpect(jsonPath("$.completed[*].key", org.hamcrest.Matchers.hasItem("WEB-150")))
                .andExpect(jsonPath("$.pending[*].key", org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("WEB-138"))))
                .andExpect(jsonPath("$.qa.passed").value(passed - 1))
                .andExpect(jsonPath("$.qa.failed").value(failed + 1));
    }

    @Test
    void assessmentsBelongToTheMeetingsSprintAndHideNotesFromWhoCantSeeThem() throws Exception {
        postJson(REVIEW + "/assessments", "{\"result\": \"not_ready\", \"justification\": \"Open bugs\","
                + " \"qaNotes\": \"TC-331 fails\", \"bugNotes\": \"WEB-145 open\"}").andExpect(status().isOk());
        String first = jdbc.queryForObject("select id from sprint_review_assessments", String.class);
        // Without the QA Center or Issues & Bugs, their notes are left out.
        jdbc.update("update project_members set restrictions = 'qa.view,bugs.view' where project_id = 'p-web'"
                + " and user_id = 'u-3'");
        actAs("u-3");
        getJson(REVIEW).andExpect(jsonPath("$.assessments[0].justification").value("Open bugs"))
                .andExpect(jsonPath("$.assessments[0].qaNotes").doesNotExist())
                .andExpect(jsonPath("$.assessments[0].bugNotes").doesNotExist());
        // Another meeting's assessment can't be approved here.
        jdbc.update("insert into meetings (id, project_id, title, agenda, starts_at, time_zone, duration_minutes,"
                + " repeat_rule, all_members, created_by, created_at, updated_at, meeting_type, sprint_id) values"
                + " ('mtg-other', 'p-web', 'Other review', '', '2026-11-06 08:00:00', 'UTC', 60, 'none', true, 'u-4',"
                + " utc_timestamp(3), utc_timestamp(3), 'sprint_review', 's-web-14')");
        actAs(MANAGER);
        postJson("/api/meetings/mtg-other/sprint-review/assessments/" + first + "/approve", "{}")
                .andExpect(status().isNotFound());
        // Another project's sprint can't be set, and a new sprint of its own leaves the old one's assessments out.
        patchJson("/api/meetings/mtg-web-review", "{\"sprintId\": \"s-pay-6\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.sprintId").exists());
        jdbc.update("insert into sprints (id, project_id, name, goal, start_date, end_date) values ('s-web-15', 'p-web',"
                + " 'Sprint 15', '', current_date + interval 8 day, current_date + interval 21 day)");
        patchJson("/api/meetings/mtg-web-review", "{\"sprintId\": \"s-web-15\"}").andExpect(status().isOk());
        getJson(REVIEW).andExpect(jsonPath("$.sprint.name").value("Sprint 15"))
                .andExpect(jsonPath("$.assessments").isEmpty());
        postJson(REVIEW + "/assessments/" + first + "/approve", "{}").andExpect(status().isNotFound());
        assertThat(count("select count(*) from sprint_review_assessments")).isEqualTo(1);
    }

    @Test
    void aBlockerInACancelledStandupDoesntBlockTheSprint() throws Exception {
        jdbc.update("update meetings set meeting_type = 'standup' where id = 'mtg-web-standup'");
        jdbc.update("insert into standup_blockers (id, meeting_id, occurrence_date, reported_by, description, task_id,"
                + " created_at, updated_at) values ('sb-1', 'mtg-web-standup', '2026-12-03', 'u-1', 'Waiting', 't-142',"
                + " utc_timestamp(3), utc_timestamp(3))");
        getJson(REVIEW).andExpect(jsonPath("$.progress.blocked").value(1));
        jdbc.update("update meetings set cancelled_at = utc_timestamp(3) where id = 'mtg-web-standup'");
        getJson(REVIEW).andExpect(jsonPath("$.progress.blocked").value(0));
    }

    @Test
    void aSprintReviewNeedsOneOfItsProjectsSprints() throws Exception {
        String body = "{\"title\": \"Sprint 14 review\", \"startsAt\": \"" + LocalDate.now().plusDays(3)
                + "T08:00:00Z\", \"timeZone\": \"UTC\", \"durationMinutes\": 60, \"repeat\": \"none\","
                + " \"allMembers\": true, \"meetingType\": \"sprint_review\"";
        postJson("/api/projects/p-web/meetings", body + "}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.sprintId").value("Choose the sprint to review."));
        postJson("/api/projects/p-web/meetings", body + ", \"sprintId\": \"s-pay-6\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.sprintId").value("Choose a sprint of this project."));
        postJson("/api/projects/p-web/meetings", body + ", \"sprintId\": \"s-web-14\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.meetingType").value("sprint_review"))
                .andExpect(jsonPath("$.sprintId").value("s-web-14"));
        // A project without sprints says so.
        jdbc.update("update tasks set sprint_id = null where project_id = 'p-fld'");
        jdbc.update("delete from sprints where project_id = 'p-fld'");
        actAs(MANAGER);
        postJson("/api/projects/p-fld/meetings", body + "}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.sprintId").value(
                        "This project has no sprints yet, so there’s no sprint to review."));
    }

    @Test
    void otherProjectsSprintReviewsStayOut() throws Exception {
        jdbc.update("update meetings set meeting_type = 'sprint_review', sprint_id = 's-pay-6' where id = 'mtg-pay-sync'");
        actAs(VIEWER); // not on Payments API
        getJson("/api/meetings/mtg-pay-sync/sprint-review").andExpect(status().isForbidden());
        getJson("/api/projects/p-pay/sprints").andExpect(status().isForbidden());
        actAs(MEMBER);
        getJson("/api/meetings/mtg-pay-sync/sprint-review").andExpect(status().isOk())
                .andExpect(jsonPath("$.sprint.name").value("Sprint 6"));
        getJson("/api/meetings/mtg-web-standup/sprint-review").andExpect(status().isNotFound());
    }
}
