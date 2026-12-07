package com.devflow.meeting;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What the Bug Review section shows (BugReviewService). */
public final class BugReviewResponses {

    /** Review decisions, from src/constants/meetingTypes.js: what the review concluded, not bug statuses. */
    public static final Map<String, String> DECISIONS;

    static {
        Map<String, String> decisions = new LinkedHashMap<>();
        decisions.put("confirmed", "Confirmed bug");
        decisions.put("ready_for_development", "Ready for development");
        decisions.put("needs_investigation", "Needs investigation");
        decisions.put("duplicate", "Duplicate");
        decisions.put("cannot_reproduce", "Cannot reproduce");
        decisions.put("expected_behavior", "Expected behavior");
        decisions.put("deferred", "Deferred");
        decisions.put("rejected", "Rejected");
        DECISIONS = Collections.unmodifiableMap(decisions);
    }

    /**
     * The review. Flags say what the signed-in user may do: propose (meetings.participate, invited or
     * the organizer), approve (bugs.triage), apply an approved decision (bugs.update or bugs.triage; the
     * bug's own rules then check each change), add bugs (meetings.manage; through meeting links).
     */
    public record BugReview(String meetingId, boolean canPropose, boolean canApprove, boolean canApply,
            boolean canAddBugs, Summary summary, List<ReviewedBug> bugs) {
    }

    /** Counts from the bugs and their decisions as they are. */
    public record Summary(int total, int critical, int highPriority, int assigned, int decided, int pending,
            int approved, int applied, int deferred, int duplicates, int needsInvestigation) {
    }

    /**
     * A bug under review, as it is now (the bug's own record), with the review's decision (null: none yet).
     * inReview: still linked to the meeting (a bug unlinked after a decision keeps it, as history).
     */
    public record ReviewedBug(String taskId, String key, String title, String description, String status,
            String severity, String priority, String reporterId, String assigneeId, Instant reportedAt,
            String stepsToReproduce, String expectedResult, String actualResult, String environment,
            String browserDevice, int reopenCount, boolean inReview, Decision decision) {
    }

    /**
     * status: proposed or approved. changes: what applying it would change on the bug now (severity,
     * priority, assignee, triage); empty when the bug already matches.
     */
    public record Decision(String id, String decision, String discussion, String followUp, String proposedSeverity,
            String proposedPriority, String proposedAssigneeId, LocalDate targetDate, String status, String proposedBy,
            Instant proposedAt, Instant updatedAt, String approvedBy, Instant approvedAt, String appliedBy,
            Instant appliedAt, long version, List<String> changes) {
    }

    /** PUT /api/meetings/{id}/bug-review/{taskId}/decision. targetDate: 2026-12-07; nulls: no change proposed. */
    public record DecisionRequest(String decision, String discussion, String followUp, String proposedSeverity,
            String proposedPriority, String proposedAssigneeId, String targetDate) {
    }

    private BugReviewResponses() {
    }
}
