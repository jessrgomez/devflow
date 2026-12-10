package com.devflow.meeting;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** What MeetingHistoryService sends. */
public final class MeetingHistoryResponses {

    /** One meeting's history, newest first. nextCursor: pass it as ?before= for the page after (null: none). */
    public record HistoryPage(String meetingId, List<HistoryEntry> entries, String nextCursor) {
    }

    /**
     * "<actor> <action> <target> <detail>", as in the activity feed. The actor is null when no longer
     * known; detail is left out when empty.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record HistoryEntry(String id, String actorId, String action, String target, String detail,
            Instant createdAt) {
    }

    /** The project's past meetings, newest first. nextBefore: pass it as ?before= for earlier ones (null: none). */
    public record PastPage(String projectId, List<PastMeeting> items, Instant nextBefore) {
    }

    /**
     * One occurrence that's over. date: the day it met in its own time zone (the minutes' date).
     * cancelled: a one-off meeting cancelled before it started. minutes: null when there are none (that
     * the user may see). decisions: logged in the Decision Log from its minutes. actionItems,
     * openActionItems: of its published minutes (an item tracking a task is open until the task is done).
     */
    public record PastMeeting(String meetingId, String title, String meetingType, Instant startsAt,
            int durationMinutes, String timeZone, LocalDate date, boolean cancelled, MinutesState minutes,
            int decisions, int openActionItems, int actionItems) {
    }

    /** status: draft (revision 0), published (revision 1, 2...) or archived. */
    public record MinutesState(String status, int revision) {
    }

    private MeetingHistoryResponses() {
    }
}
