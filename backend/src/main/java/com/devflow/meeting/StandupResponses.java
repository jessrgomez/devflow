package com.devflow.meeting;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** What the Daily Standup section shows (StandupService). */
public final class StandupResponses {

    /**
     * One standup day.
     *   days           the standup's days up to today, the most recent first (at most 14); empty before its first
     *   canSeeAll      the updates and blockers are shown (participants, the organizer, meetings.manage);
     *                  everyone else who sees Meetings gets the counts only
     *   canSubmit      the signed-in user may post their own update for this day
     *   participantIds the people invited now, and anyone else who posted an update that day
     *   updates        everyone's updates that day (empty unless canSeeAll)
     *   blockers       the blockers not yet resolved, and those reported that day (without canSeeAll: only the
     *                  ones the viewer reported or is responsible for)
     */
    public record Standup(String meetingId, LocalDate date, List<LocalDate> days, boolean canSeeAll, boolean canSubmit,
            List<String> participantIds, Summary summary, List<Update> updates, List<Blocker> blockers) {
    }

    /**
     * Counts from the records themselves: no rate is worked out from updates nobody posted.
     * pendingIds and needHelpIds are empty unless the viewer sees the updates.
     */
    public record Summary(int participants, int submitted, int pending, int completedTasks, int plannedTasks,
            int activeBlockers, int needHelp, List<String> pendingIds, List<String> needHelpIds) {
    }

    public record Update(String id, String userId, LocalDate date, String yesterday, String today, String notes,
            boolean needsHelp, List<TaskRef> completedTasks, List<TaskRef> todayTasks, Instant submittedAt,
            Instant updatedAt, long version) {
    }

    /** A task as it is now (its status from the task itself, never from the standup). */
    public record TaskRef(String taskId, String key, String title, String type, String status, String bugStatus,
            String assigneeId) {
    }

    /** task: null when none is linked (or it's a bug the viewer can't see: taskHidden). */
    public record Blocker(String id, LocalDate date, String reportedBy, String description, TaskRef task,
            boolean taskHidden, String responsibleId, LocalDate followUpDate, String resolution, String resolvedBy,
            Instant resolvedAt, Instant createdAt, long version) {
    }

    /** PUT /api/meetings/{id}/standup/{date}/mine. */
    public record UpdateRequest(String yesterday, String today, String notes, Boolean needsHelp,
            List<String> completedTaskIds, List<String> todayTaskIds) {
    }

    /** POST /api/meetings/{id}/standup/{date}/blockers. followUpDate: 2026-12-07. */
    public record BlockerRequest(String description, String taskId, String responsibleId, String followUpDate) {
    }

    private StandupResponses() {
    }
}
