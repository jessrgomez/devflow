package com.devflow.meeting;

import java.util.List;
import java.util.Map;

/**
 * POST /api/projects/{projectId}/meetings body (meetingValidation.toMeetingPayload).
 * startsAt: an ISO instant ("2026-12-07T01:30:00Z"); timeZone: an IANA name ("Asia/Manila").
 * agenda: free text (the form's "Description"); agendaItems: [{ title, description, durationMinutes }]
 * in order, optional (read as JSON objects so a wrong value gets its own message).
 * meetingType: general (when left out), standup, bug_review or sprint_review; sprintId: the sprint a
 * Sprint Review is about (one of the project's sprints; ignored for other types).
 */
public record MeetingRequest(String title, String agenda, String startsAt, String timeZone, Integer durationMinutes,
        String repeat, Boolean allMembers, List<String> attendeeIds, String url,
        List<Map<String, Object>> agendaItems, String meetingType, String sprintId) {
}
