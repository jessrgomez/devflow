package com.devflow.meeting;

import java.time.LocalDate;
import java.util.List;

/**
 * The content of a meeting's minutes, as written (the working copy in meeting_minutes.draft) and as
 * published (each revision in meeting_minutes_revisions), stored as JSON. Plain text only: nothing in it
 * is ever rendered as HTML.
 *
 * Meeting information starts from the meeting (MeetingMinutesService.template) and can be corrected:
 * title, start and end time (HH:mm in the meeting's time zone), organizer and who attended. The date,
 * time zone and kind of meeting are the meeting's own and always set by the server.
 */
public record MinutesContent(
        String title,
        LocalDate date,
        String startTime,
        String endTime,
        String timeZone,
        String organizerId,
        String meetingType,
        List<String> attendeeIds,
        String objectives,
        List<AgendaEntry> agenda,
        List<String> discussion,
        List<String> observations,
        List<String> decisions,
        List<ActionItem> actionItems,
        LocalDate nextMeetingDate,
        String nextMeetingTime,
        String nextMeetingNote) {

    /** Stored content written before a field existed, or sent without it: empty lists and texts, never null. */
    public MinutesContent {
        attendeeIds = attendeeIds == null ? List.of() : attendeeIds;
        objectives = objectives == null ? "" : objectives;
        agenda = agenda == null ? List.of() : agenda;
        discussion = discussion == null ? List.of() : discussion;
        observations = observations == null ? List.of() : observations;
        decisions = decisions == null ? List.of() : decisions;
        actionItems = actionItems == null ? List.of() : actionItems;
        nextMeetingNote = nextMeetingNote == null ? "" : nextMeetingNote;
    }

    /** A topic, and what was noted about it. */
    public record AgendaEntry(String title, String notes) {
        public AgendaEntry {
            title = title == null ? "" : title;
            notes = notes == null ? "" : notes;
        }
    }

    /**
     * Something to do after the meeting. id is stable across revisions (its progress is kept with it);
     * taskId links the DevFlow task or bug that tracks it, in the meeting's own project.
     */
    public record ActionItem(String id, String title, String description, String ownerId, String priority,
            LocalDate dueDate, String status, String taskId) {
        public ActionItem {
            title = title == null ? "" : title;
            description = description == null ? "" : description;
        }
    }
}
