package com.devflow.meeting;

import java.time.Instant;
import java.util.List;

/**
 * A meeting as the frontend shows it.
 *   agenda       free text, shown as its "Description"
 *   agendaItems  the agenda's topics in order: { title, description, durationMinutes (null: not given) }
 *   url          its own link, or null when it uses the project's call link
 *   joinUrl      the link to join: its own, else the project's (null when neither is set)
 *   occurrences  the starts in the range asked for (lists only; empty for a single meeting)
 *   meetingType  general, standup, bug_review or sprint_review (MeetingTypes)
 *   sprintId     the sprint a Sprint Review is about (null for other types)
 */
public record MeetingResponse(String id, String projectId, String title, String agenda,
        List<AgendaItem> agendaItems, Instant startsAt, String timeZone, int durationMinutes, String repeat,
        boolean allMembers, List<String> attendeeIds, String url,
        String joinUrl, String createdBy, Instant createdAt, Instant updatedAt, Instant cancelledAt,
        String cancelledBy, Long version, List<Instant> occurrences, String meetingType, String sprintId) {

    static MeetingResponse from(Meeting meeting, String projectUrl, List<Instant> occurrences) {
        String joinUrl = meeting.getUrl() != null ? meeting.getUrl() : projectUrl;
        return new MeetingResponse(meeting.getId(), meeting.getProjectId(), meeting.getTitle(), meeting.getAgenda(),
                meeting.getAgendaItems(), meeting.getStartsAt(), meeting.getTimeZone(), meeting.getDurationMinutes(),
                meeting.getRepeat(), meeting.isAllMembers(), meeting.getAttendeeIds(), meeting.getUrl(),
                MeetingLinks.isAllowed(joinUrl) ? joinUrl : null, meeting.getCreatedBy(), meeting.getCreatedAt(),
                meeting.getUpdatedAt(), meeting.getCancelledAt(), meeting.getCancelledBy(), meeting.getVersion(),
                List.copyOf(occurrences), meeting.getMeetingType(), meeting.getSprintId());
    }
}
