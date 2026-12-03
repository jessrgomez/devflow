package com.devflow.meeting;

import java.util.List;

/**
 * POST /api/projects/{projectId}/meetings body (meetingValidation.toMeetingPayload).
 * startsAt: an ISO instant ("2026-12-07T01:30:00Z"); timeZone: an IANA name ("Asia/Manila").
 */
public record MeetingRequest(String title, String agenda, String startsAt, String timeZone, Integer durationMinutes,
        String repeat, Boolean allMembers, List<String> attendeeIds, String url) {
}
