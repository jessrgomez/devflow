package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Bug Review. Demo data: "Sprint review prep" (mtg-web-review) of Customer Portal invites Sofia (u-4, a
 * manager, who scheduled it), Alex (u-1, a member) and Priya (u-2); here it's made a Bug Review with
 * three bugs under review: WEB-145 (t-145, open, critical), WEB-131 (t-131, triaged) and WEB-147 (t-147,
 * in progress, Marcus's). Members may take part but not triage bugs or assign them to others; managers may.
 */
class BugReviewIT extends ApiIntegrationTest {

    private static final String REVIEW = "/api/meetings/mtg-web-review/bug-review";

    @BeforeEach
    void makeItABugReview() throws Exception {
        jdbc.update("update meetings set meeting_type = 'bug_review' where id = 'mtg-web-review'");
        postJson("/api/meetings/mtg-web-review/work-items", "{\"taskIds\": [\"t-145\", \"t-147\", \"t-131\"]}")
                .andExpect(status().isOk());
    }

    private String decision(String taskId) {
        return REVIEW + "/" + taskId + "/decision";
    }

    private String bugRow(String taskId) {
        return jdbc.queryForMap("select * from tasks where id = ?", taskId).toString()
                + jdbc.queryForMap("select * from bug_details where task_id = ?", taskId);
    }

    @Test
    void listsTheBugsUnderReviewWithTheirDetails() throws Exception {
        getJson(REVIEW).andExpect(status().isOk())
                .andExpect(jsonPath("$.bugs[*].key", contains("WEB-145", "WEB-131", "WEB-147")))
                .andExpect(jsonPath("$.bugs[0].severity").value("critical"))
                .andExpect(jsonPath("$.bugs[0].status").value("open"))
                .andExpect(jsonPath("$.bugs[0].stepsToReproduce").exists())
                .andExpect(jsonPath("$.bugs[0].reportedAt").exists())
                .andExpect(jsonPath("$.bugs[0].decision").doesNotExist())
                .andExpect(jsonPath("$.bugs[1].status").value("triaged"))
                .andExpect(jsonPath("$.summary.total").value(3))
                .andExpect(jsonPath("$.summary.critical").value(1))
                .andExpect(jsonPath("$.summary.highPriority").value(3))
                .andExpect(jsonPath("$.summary.pending").value(3))
                .andExpect(jsonPath("$.canPropose").value(true))
                .andExpect(jsonPath("$.canApprove").value(false))
                .andExpect(jsonPath("$.canAddBugs").value(true));
        // A story linked to the meeting isn't a bug under review.
        postJson("/api/meetings/mtg-web-review/work-items", "{\"taskIds\": [\"t-142\"]}").andExpect(status().isOk());
        getJson(REVIEW).andExpect(jsonPath("$.bugs", hasSize(3)));
        putJson(decision("t-142"), "{\"decision\": \"confirmed\"}").andExpect(status().isNotFound());
    }

    @Test
    void aDecisionIsProposedApprovedAndOnlyThenAppliedThroughTheBugsOwnRules() throws Exception {
        String before = bugRow("t-145");
        putJson(decision("t-145"), "{\"decision\": \"ready_for_development\", \"discussion\": \"Safari only, but"
                + " every Safari user\", \"followUp\": \"Check Safari 18 too\", \"proposedSeverity\": \"major\","
                + " \"proposedPriority\": \"high\", \"proposedAssigneeId\": \"u-3\", \"targetDate\": \"2026-12-20\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bugs[0].decision.status").value("proposed"))
                .andExpect(jsonPath("$.bugs[0].decision.proposedBy").value(MEMBER))
                .andExpect(jsonPath("$.bugs[0].decision.targetDate").value("2026-12-20"))
                .andExpect(jsonPath("$.bugs[0].decision.changes", contains("severity", "priority", "assignee",
                        "triage")))
                .andExpect(jsonPath("$.summary.decided").value(1))
                .andExpect(jsonPath("$.summary.pending").value(3));
        // A proposal changes nothing on the bug.
        assertThat(bugRow("t-145")).isEqualTo(before);
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("recorded a review decision on"))
                .andExpect(jsonPath("$[0].target").value("WEB-145"));

        // Alex may not triage bugs: he can't approve.
        postEmpty(decision("t-145") + "/approve").andExpect(status().isForbidden());
        actAs(MANAGER);
        postEmpty(decision("t-145") + "/approve").andExpect(status().isOk())
                .andExpect(jsonPath("$.bugs[0].decision.status").value("approved"))
                .andExpect(jsonPath("$.bugs[0].decision.approvedBy").value(MANAGER))
                .andExpect(jsonPath("$.summary.approved").value(1))
                .andExpect(jsonPath("$.summary.pending").value(2));
        assertThat(bugRow("t-145")).isEqualTo(before);
        // The developer the review proposes is told.
        assertThat(count("select count(*) from notifications where type = 'meeting_action' and user_id = 'u-3'"
                + " and target = 'WEB-145'")).isEqualTo(1);
        postEmpty(decision("t-145") + "/approve").andExpect(status().isConflict());
        // Approved: final for this review.
        putJson(decision("t-145"), "{\"decision\": \"deferred\"}").andExpect(status().isConflict());

        // Alex can't give the bug to Marcus or triage it: nothing is applied, nothing recorded.
        actAs(MEMBER);
        postEmpty(decision("t-145") + "/apply").andExpect(status().isForbidden());
        assertThat(bugRow("t-145")).isEqualTo(before);
        assertThat(jdbc.queryForObject("select applied_at from bug_review_decisions", Object.class)).isNull();

        actAs(MANAGER);
        postEmpty(decision("t-145") + "/apply").andExpect(status().isOk())
                .andExpect(jsonPath("$.bugs[?(@.key == 'WEB-145')].severity", contains("major")))
                .andExpect(jsonPath("$.bugs[?(@.key == 'WEB-145')].priority", contains("high")))
                .andExpect(jsonPath("$.bugs[?(@.key == 'WEB-145')].assigneeId", contains("u-3")))
                .andExpect(jsonPath("$.bugs[?(@.key == 'WEB-145')].status", contains("triaged")))
                .andExpect(jsonPath("$.bugs[?(@.key == 'WEB-145')].decision.appliedBy", contains(MANAGER)))
                .andExpect(jsonPath("$.bugs[?(@.key == 'WEB-145')].decision.changes[*]").isEmpty())
                .andExpect(jsonPath("$.summary.applied").value(1));
        // Through the bug's own history, and never closed.
        assertThat(jdbc.queryForList("select type from bug_events where task_id = 't-145' order by created_at",
                String.class)).contains("updated", "transition");
        assertThat(jdbc.queryForObject("select status from bug_details where task_id = 't-145'", String.class))
                .isEqualTo("triaged");
        postEmpty(decision("t-145") + "/apply").andExpect(status().isConflict());
        getJson("/api/projects/p-web/activity?limit=5")
                .andExpect(jsonPath("$[*].action", org.hamcrest.Matchers.hasItem("applied the review decision to")));
    }

    @Test
    void rejectingTakesTriageAndOnlyParticipantsDecide() throws Exception {
        putJson(decision("t-147"), "{\"decision\": \"rejected\"}").andExpect(status().isForbidden());
        actAs(MANAGER);
        putJson(decision("t-147"), "{\"decision\": \"rejected\", \"discussion\": \"Works as designed\"}")
                .andExpect(status().isOk());
        // Marcus isn't invited; Hana is a viewer.
        actAs("u-3");
        putJson(decision("t-131"), "{\"decision\": \"confirmed\"}").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(BugReviewService.NOT_INVITED));
        getJson(REVIEW).andExpect(status().isOk()).andExpect(jsonPath("$.canPropose").value(false));
        actAs(VIEWER);
        putJson(decision("t-131"), "{\"decision\": \"confirmed\"}").andExpect(status().isForbidden());
        // Without Issues & Bugs there's no bug review to see.
        actAs(MEMBER);
        jdbc.update("update project_members set restrictions = 'bugs.view' where project_id = 'p-web' and user_id = 'u-1'");
        getJson(REVIEW).andExpect(status().isForbidden());
    }

    @Test
    void checksWhatIsProposed() throws Exception {
        putJson(decision("t-145"), "{\"decision\": \"closed\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.decision").exists());
        putJson(decision("t-145"), "{\"decision\": \"confirmed\", \"proposedSeverity\": \"high\","
                + " \"proposedPriority\": \"urgent\", \"targetDate\": \"soon\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.targetDate").exists());
        putJson(decision("t-145"), "{\"decision\": \"confirmed\", \"proposedSeverity\": \"high\","
                + " \"proposedPriority\": \"urgent\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.proposedSeverity").exists())
                .andExpect(jsonPath("$.errors.proposedPriority").exists());
        putJson(decision("t-145"), "{\"decision\": \"confirmed\", \"proposedAssigneeId\": \"u-7\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.proposedAssigneeId").exists());
        putJson(decision("t-145"), "{\"decision\": \"confirmed\", \"discussion\": \"" + "x".repeat(2001) + "\"}")
                .andExpect(status().isBadRequest());
        putJson(decision("t-127"), "{\"decision\": \"confirmed\"}").andExpect(status().isNotFound());
        postEmpty(decision("t-131") + "/approve").andExpect(status().isForbidden());
        actAs(MANAGER);
        postEmpty(decision("t-131") + "/approve").andExpect(status().isConflict());
        postEmpty(decision("t-131") + "/apply").andExpect(status().isConflict());
        assertThat(count("select count(*) from bug_review_decisions")).isZero();
    }

    @Test
    void theSummaryCountsTheDecisionsAndADecidedBugStaysAsHistory() throws Exception {
        putJson(decision("t-145"), "{\"decision\": \"deferred\"}").andExpect(status().isOk());
        putJson(decision("t-131"), "{\"decision\": \"duplicate\"}").andExpect(status().isOk());
        putJson(decision("t-147"), "{\"decision\": \"needs_investigation\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.deferred").value(1))
                .andExpect(jsonPath("$.summary.duplicates").value(1))
                .andExpect(jsonPath("$.summary.needsInvestigation").value(1))
                .andExpect(jsonPath("$.summary.decided").value(3));
        // Editing a proposal keeps one decision per bug.
        putJson(decision("t-147"), "{\"decision\": \"confirmed\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.needsInvestigation").value(0));
        assertThat(count("select count(*) from bug_review_decisions")).isEqualTo(3);
        // Unlinked after a decision: still listed (not in review any more), not decided again.
        deleteRequest("/api/meetings/mtg-web-review/work-items/t-147").andExpect(status().isNoContent());
        getJson(REVIEW).andExpect(jsonPath("$.bugs[*].key", containsInAnyOrder("WEB-145", "WEB-131", "WEB-147")))
                .andExpect(jsonPath("$.bugs[?(@.key == 'WEB-147')].inReview", contains(false)));
        putJson(decision("t-147"), "{\"decision\": \"deferred\"}").andExpect(status().isNotFound());
    }

    @Test
    void onlySomeoneWhoMayEditBugsAppliesASeverityChangeAndTheResponseShowsIt() throws Exception {
        String before = bugRow("t-147");
        putJson(decision("t-147"), "{\"decision\": \"deferred\", \"proposedSeverity\": \"minor\"}")
                .andExpect(status().isOk());
        actAs(MANAGER);
        postEmpty(decision("t-147") + "/approve").andExpect(status().isOk());
        // Alex without "Edit bugs": refused, nothing changes.
        actAs(MEMBER);
        jdbc.update("update project_members set restrictions = 'bugs.update' where project_id = 'p-web' and user_id = 'u-1'");
        getJson(REVIEW).andExpect(jsonPath("$.canApply").value(false));
        postEmpty(decision("t-147") + "/apply").andExpect(status().isForbidden());
        assertThat(bugRow("t-147")).isEqualTo(before);
        // With it: the severity changes, and the answer already shows it.
        jdbc.update("update project_members set restrictions = '' where project_id = 'p-web' and user_id = 'u-1'");
        postEmpty(decision("t-147") + "/apply").andExpect(status().isOk())
                .andExpect(jsonPath("$.bugs[?(@.key == 'WEB-147')].severity", contains("minor")))
                .andExpect(jsonPath("$.bugs[?(@.key == 'WEB-147')].decision.changes[*]").isEmpty());
        assertThat(jdbc.queryForObject("select severity from bug_details where task_id = 't-147'", String.class))
                .isEqualTo("minor");
        // A deferred bug isn't triaged or closed.
        assertThat(jdbc.queryForObject("select status from bug_details where task_id = 't-147'", String.class))
                .isEqualTo("in_progress");
    }

    @Test
    void anApprovalOfAProposalThatChangedSinceIsRefused() throws Exception {
        putJson(decision("t-131"), "{\"decision\": \"confirmed\"}").andExpect(status().isOk());
        long seen = jdbc.queryForObject("select version from bug_review_decisions", Long.class);
        putJson(decision("t-131"), "{\"decision\": \"rejected\"}").andExpect(status().isForbidden());
        putJson(decision("t-131"), "{\"decision\": \"deferred\"}").andExpect(status().isOk());
        actAs(MANAGER);
        mvc.perform(post(decision("t-131") + "/approve").with(signedIn()).with(csrf()).header("If-Match", "\"" + seen + "\""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.current.bugs[?(@.key == 'WEB-131')].decision.decision", contains("deferred")));
        assertThat(jdbc.queryForObject("select status from bug_review_decisions", String.class)).isEqualTo("proposed");
        mvc.perform(post(decision("t-131") + "/approve").with(signedIn()).with(csrf()).header("If-Match", "\"" + (seen + 1) + "\""))
                .andExpect(status().isOk());
    }

    @Test
    void anotherProjectsBugsAreNotReviewableAndABugIsListedOnce() throws Exception {
        putJson(decision("t-p63"), "{\"decision\": \"confirmed\"}").andExpect(status().isNotFound());
        postJson("/api/meetings/mtg-web-review/work-items", "{\"taskIds\": [\"t-p63\"]}").andExpect(status().isBadRequest());
        postJson("/api/meetings/mtg-web-review/work-items", "{\"taskIds\": [\"t-145\", \"t-145\"]}")
                .andExpect(status().isOk());
        getJson(REVIEW).andExpect(jsonPath("$.bugs", hasSize(3)));
        assertThat(count("select count(*) from meeting_work_items where meeting_id = 'mtg-web-review'")).isEqualTo(3);
        assertThat(count("select count(*) from bug_review_decisions")).isZero();
    }

    @Test
    void aCancelledReviewIsClosedAndOtherMeetingsHaveNone() throws Exception {
        actAs(MANAGER);
        postEmpty("/api/meetings/mtg-web-review/cancel").andExpect(status().isOk());
        getJson(REVIEW).andExpect(status().isOk()).andExpect(jsonPath("$.canPropose").value(false))
                .andExpect(jsonPath("$.canApprove").value(false));
        putJson(decision("t-145"), "{\"decision\": \"confirmed\"}").andExpect(status().isConflict());
        getJson("/api/meetings/mtg-web-standup/bug-review").andExpect(status().isNotFound());
    }
}
