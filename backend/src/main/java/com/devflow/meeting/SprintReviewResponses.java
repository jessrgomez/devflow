package com.devflow.meeting;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What the Sprint Review section shows (SprintReviewService). */
public final class SprintReviewResponses {

    /** Release readiness results, from src/constants/meetingTypes.js. Never a release's or deployment's status. */
    public static final Map<String, String> RESULTS;

    static {
        Map<String, String> results = new LinkedHashMap<>();
        results.put("ready", "Ready for Release");
        results.put("ready_with_known_issues", "Ready with Known Issues");
        results.put("not_ready", "Not Ready");
        results.put("pending_review", "Pending Review");
        RESULTS = Collections.unmodifiableMap(results);
    }

    /**
     * The review of the meeting's sprint. The sprint's work is the tasks whose sprint it is (tasks.sprint_id).
     * bugsHidden / qaHidden: the viewer doesn't see Issues & Bugs / the QA Center, so bugs are left out of
     * every list and count, and qa is null. canAssess: meetings.manage; canApprove: releases.manage.
     */
    public record SprintReview(String meetingId, SprintInfo sprint, boolean bugsHidden, boolean qaHidden,
            Progress progress, List<CompletedTask> completed, List<PendingTask> pending, Qa qa, Blockers blockers,
            List<Assessment> assessments, boolean canAssess, boolean canApprove) {
    }

    public record SprintInfo(String id, String name, String goal, LocalDate startDate, LocalDate endDate,
            boolean ended) {
    }

    /**
     * Counts of the sprint's tasks by their own status: done (Done), inProgress (In progress, In review,
     * In QA), pending (To do). blocked: unfinished tasks with a blocker not yet resolved in a Daily Standup
     * (tasks have no "blocked" status). DevFlow has no "cancelled" status, so none are counted.
     */
    public record Progress(int total, int done, int inProgress, int pending, int blocked) {
    }

    /** completedAt: when it was moved to Done (the activity feed), or a bug verified or closed; null if unknown. */
    public record CompletedTask(String taskId, String key, String title, String type, String assigneeId,
            Instant completedAt) {
    }

    /** delayReason: the latest unresolved standup blocker on it, when the viewer can see that standup. */
    public record PendingTask(String taskId, String key, String title, String type, String status, String bugStatus,
            String assigneeId, LocalDate dueDate, boolean overdue, boolean blocked, String delayReason) {
    }

    /**
     * The test cases linked to the sprint's tasks, by their newest result. passRate: passed of executed
     * (percent), null when nothing ran: tests not run never count. defects: bugs reported from these tests
     * or about the sprint's tasks (null without Issues & Bugs); reopenedDefects: those reopened at least once.
     */
    public record Qa(int testCases, int executed, int notExecuted, int passed, int failed, int blocked,
            Integer passRate, Integer defects, Integer reopenedDefects) {
    }

    public record Blockers(List<PendingTask> blockedTasks, List<BugRef> outstandingBugs, List<PendingTask> delayed,
            List<QaFailure> qaFailures) {
    }

    public record BugRef(String taskId, String key, String title, String status, String severity, String priority,
            String assigneeId, int reopenCount) {
    }

    /** A test case whose newest result is failed or blocked. taskKey: null when it's a bug the viewer can't see. */
    public record QaFailure(String testCaseId, String caseKey, String title, String status, String taskKey,
            Instant executedAt) {
    }

    /**
     * current: the newest assessment of the meeting's sprint (the others are kept as history). qaNotes and
     * bugNotes are null for people who don't see the QA Center or Issues & Bugs. The justification and
     * concerns are read by everyone who sees the meeting.
     */
    public record Assessment(String id, String sprintId, String result, String developmentNotes, String qaNotes,
            String bugNotes, String blockerNotes, String deploymentNotes, String justification, String concerns,
            String assessedBy, Instant assessedAt, String approvedBy, Instant approvedAt, String approvalNotes,
            boolean current) {
    }

    public record AssessmentRequest(String result, String developmentNotes, String qaNotes, String bugNotes,
            String blockerNotes, String deploymentNotes, String justification, String concerns) {
    }

    public record ApprovalRequest(String notes) {
    }

    private SprintReviewResponses() {
    }
}
