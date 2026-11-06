package com.devflow.bug;

import static com.devflow.auth.ProjectPermission.ASSIGN_TASKS;
import static com.devflow.auth.ProjectPermission.CHAT;
import static com.devflow.auth.ProjectPermission.CLOSE_BUGS;
import static com.devflow.auth.ProjectPermission.REOPEN_BUGS;
import static com.devflow.auth.ProjectPermission.UPDATE_BUGS;
import static com.devflow.auth.ProjectPermission.RUN_QA;
import static com.devflow.auth.ProjectPermission.TRIAGE_BUGS;
import static com.devflow.auth.ProjectPermission.VERIFY_BUGS;
import static com.devflow.auth.ProjectPermission.VIEW;
import static org.assertj.core.api.Assertions.assertThat;

import com.devflow.bug.BugWorkflow.Action;
import com.devflow.bug.BugWorkflow.Actor;
import com.devflow.bug.BugWorkflow.BugState;
import com.devflow.bug.BugWorkflow.Denial;
import com.devflow.auth.ProjectPermission;
import com.devflow.auth.ProjectPermissions;
import com.devflow.auth.Role;
import com.devflow.project.ProjectRole;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BugWorkflowTest {

    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");
    /** A developer: views, creates and edits tasks and bugs, reopens bugs and chats. */
    private static final Set<ProjectPermission> WORKER =
            ProjectPermissions.of(com.devflow.auth.RoleGrants.defaults(), Role.MEMBER, true, ProjectRole.FRONTEND_DEVELOPER);
    private static final Actor LEAD = new Actor("u-4", EnumSet.allOf(ProjectPermission.class));
    private static final Actor DEVELOPER = new Actor("u-3", WORKER);
    private static final Actor TESTER = new Actor("u-2", with(VERIFY_BUGS, RUN_QA));
    private static final Actor REPORTER = new Actor("u-1", WORKER);
    /** An admin with no project role: can triage and close, but not verify. */
    private static final Actor ADMIN = new Actor("u-5", with(ASSIGN_TASKS, TRIAGE_BUGS, CLOSE_BUGS, RUN_QA));

    private static Set<ProjectPermission> with(ProjectPermission... extra) {
        Set<ProjectPermission> permissions = EnumSet.copyOf(WORKER);
        permissions.addAll(List.of(extra));
        return permissions;
    }

    private static BugState bug(String status) {
        return new BugState(status, "u-3", "u-1", BugMeta.CLOSED.equals(status) ? NOW.minus(Duration.ofDays(5)) : null);
    }

    @Test
    void eachStepOnlyStartsFromItsStatuses() {
        Denial denial = BugWorkflow.denial(Action.PASS_QA, TESTER, bug(BugMeta.IN_PROGRESS), NOW);
        assertThat(denial.kind()).isEqualTo(Denial.Kind.STATE);
        assertThat(denial.message()).isEqualTo("This bug is in progress now, so you can’t verify it.");
        assertThat(BugWorkflow.denial(Action.CLOSE, LEAD, bug(BugMeta.READY_FOR_QA), NOW).kind())
                .isEqualTo(Denial.Kind.STATE);
    }

    @Test
    void onlyLeadsTriage() {
        assertThat(BugWorkflow.denial(Action.TRIAGE, LEAD, bug(BugMeta.OPEN), NOW)).isNull();
        assertThat(BugWorkflow.denial(Action.TRIAGE, DEVELOPER, bug(BugMeta.OPEN), NOW).kind())
                .isEqualTo(Denial.Kind.NOT_ALLOWED);
    }

    @Test
    void startingWorkNeedsAnAssigneeAndIsTheirs() {
        BugState unassigned = new BugState(BugMeta.TRIAGED, null, "u-1", null);
        assertThat(BugWorkflow.denial(Action.START, LEAD, unassigned, NOW).kind()).isEqualTo(Denial.Kind.MISSING_INFO);
        assertThat(BugWorkflow.denial(Action.START, DEVELOPER, bug(BugMeta.TRIAGED), NOW)).isNull();
        assertThat(BugWorkflow.denial(Action.START, TESTER, bug(BugMeta.TRIAGED), NOW).kind())
                .isEqualTo(Denial.Kind.NOT_ALLOWED);
    }

    @Test
    void theDeveloperCantTestTheirOwnFix() {
        assertThat(BugWorkflow.denial(Action.START_QA, DEVELOPER, bug(BugMeta.READY_FOR_QA), NOW).message())
                .isEqualTo("You worked on this fix, so someone else has to test it.");
        assertThat(BugWorkflow.denial(Action.PASS_QA, DEVELOPER, bug(BugMeta.QA_TESTING), NOW)).isNotNull();
        // Not even a lead who is also the assignee.
        BugState leadsOwnFix = new BugState(BugMeta.QA_TESTING, "u-4", "u-1", null);
        assertThat(BugWorkflow.denial(Action.PASS_QA, LEAD, leadsOwnFix, NOW)).isNotNull();
        assertThat(BugWorkflow.denial(Action.PASS_QA, TESTER, bug(BugMeta.QA_TESTING), NOW)).isNull();
        // Testing needs bugs.verify: not every member, and not an admin without a QA or lead role.
        assertThat(BugWorkflow.denial(Action.START_QA, REPORTER, bug(BugMeta.READY_FOR_QA), NOW).message())
                .isEqualTo("Only the project’s QA Engineers, Team Lead or Tech Lead can test and verify fixes.");
        assertThat(BugWorkflow.denial(Action.PASS_QA, ADMIN, bug(BugMeta.QA_TESTING), NOW)).isNotNull();
        assertThat(BugWorkflow.denial(Action.TRIAGE, ADMIN, bug(BugMeta.OPEN), NOW)).isNull();
        // Failing QA is never blocked: finding a problem is always welcome.
        assertThat(BugWorkflow.denial(Action.FAIL_QA, DEVELOPER, bug(BugMeta.QA_TESTING), NOW)).isNull();
    }

    @Test
    void whoeverWorkedOnTheFixCantTestItEvenIfNoLongerAssigned() {
        BugState reassigned = new BugState(BugMeta.QA_TESTING, "u-1", "u-1", null, Set.of("u-2"));
        assertThat(BugWorkflow.denial(Action.PASS_QA, TESTER, reassigned, NOW).message())
                .isEqualTo("You worked on this fix, so someone else has to test it.");
        assertThat(BugWorkflow.denial(Action.PASS_QA, LEAD, reassigned, NOW)).isNull();
    }

    @Test
    void closingIsForTheReporterOrALead() {
        assertThat(BugWorkflow.denial(Action.CLOSE, REPORTER, bug(BugMeta.VERIFIED), NOW)).isNull();
        assertThat(BugWorkflow.denial(Action.CLOSE, LEAD, bug(BugMeta.VERIFIED), NOW)).isNull();
        assertThat(BugWorkflow.denial(Action.CLOSE, DEVELOPER, bug(BugMeta.VERIFIED), NOW).kind())
                .isEqualTo(Denial.Kind.NOT_ALLOWED);
    }

    @Test
    void closedBugsCanBeReopenedFor90Days() {
        assertThat(BugWorkflow.denial(Action.REOPEN, TESTER, bug(BugMeta.CLOSED), NOW)).isNull();
        BugState longClosed = new BugState(BugMeta.CLOSED, "u-3", "u-1", NOW.minus(Duration.ofDays(90)));
        assertThat(BugWorkflow.denial(Action.REOPEN, TESTER, longClosed, NOW).kind()).isEqualTo(Denial.Kind.STATE);
        assertThat(BugWorkflow.denial(Action.REOPEN, TESTER, bug(BugMeta.VERIFIED), NOW)).isNull();
    }

    @Test
    void someStepsNeedANote() {
        assertThat(BugWorkflow.noteProblem(Action.SUBMIT_FOR_QA, "")).isEqualTo("Describe the fix, so QA knows what to test.");
        assertThat(BugWorkflow.noteProblem(Action.FAIL_QA, "")).isEqualTo("Describe what still fails.");
        assertThat(BugWorkflow.noteProblem(Action.REOPEN, "")).isEqualTo("Explain why the bug is back.");
        assertThat(BugWorkflow.noteProblem(Action.TRIAGE, "")).isNull();
        assertThat(BugWorkflow.noteProblem(Action.PASS_QA, "x".repeat(1001))).startsWith("Keep the note under 1000");
    }

    @Test
    void restrictionsSwitchOffBothThePermissionAndOwnership() {
        Actor reporterWhoCantClose = restricted("u-1", WORKER, CLOSE_BUGS);
        assertThat(BugWorkflow.denial(Action.CLOSE, reporterWhoCantClose, bug(BugMeta.VERIFIED), NOW))
                .as("restricting it switches the reporter path off too").isNotNull();
        Actor reporterWhoCantEdit = restricted("u-1", WORKER, UPDATE_BUGS);
        assertThat(BugWorkflow.denial(Action.CLOSE, reporterWhoCantEdit, bug(BugMeta.VERIFIED), NOW).message())
                .isEqualTo("Only the reporter or a lead can close this bug."); // so does restricting bugs.update

        Actor leadWhoCantClose = restricted("u-4", EnumSet.allOf(ProjectPermission.class), CLOSE_BUGS);
        assertThat(BugWorkflow.denial(Action.CLOSE, leadWhoCantClose, bug(BugMeta.VERIFIED), NOW).message())
                .isEqualTo("“Close bugs” is turned off for you in this project. Ask its Project Manager or Team Lead"
                        + " if you need it.");
        Actor leadReporterWhoCantClose = restricted("u-1", EnumSet.allOf(ProjectPermission.class), CLOSE_BUGS);
        assertThat(BugWorkflow.denial(Action.CLOSE, leadReporterWhoCantClose, bug(BugMeta.VERIFIED), NOW))
                .as("a restriction wins over owning the bug").isNotNull();

        Actor testerWhoCantVerify = restricted("u-2", with(VERIFY_BUGS, RUN_QA), VERIFY_BUGS);
        assertThat(BugWorkflow.available(testerWhoCantVerify, bug(BugMeta.READY_FOR_QA), NOW))
                .as("QA is off for them, so failing the fix is too").isEmpty();
        assertThat(BugWorkflow.available(REPORTER, bug(BugMeta.READY_FOR_QA), NOW))
                .as("a developer who isn't its assignee doesn't fail a fix").isEmpty();
        Actor cantReopen = restricted("u-3", WORKER, REOPEN_BUGS);
        assertThat(BugWorkflow.available(cantReopen, bug(BugMeta.VERIFIED), NOW)).isEmpty();
    }

    private static Actor restricted(String userId, Set<ProjectPermission> granted, ProjectPermission... off) {
        return new Actor(userId, new ProjectPermissions.Result(granted, Set.of(off)));
    }

    @Test
    void availableListsWhatThePersonCanDoNow() {
        assertThat(BugWorkflow.available(LEAD, bug(BugMeta.OPEN), NOW)).containsExactly("triage");
        assertThat(BugWorkflow.available(TESTER, bug(BugMeta.READY_FOR_QA), NOW)).containsExactly("start_qa", "fail_qa");
        assertThat(BugWorkflow.available(DEVELOPER, bug(BugMeta.READY_FOR_QA), NOW)).containsExactly("fail_qa");
        assertThat(BugWorkflow.available(REPORTER, bug(BugMeta.VERIFIED), NOW)).containsExactly("close", "reopen");
    }
}
