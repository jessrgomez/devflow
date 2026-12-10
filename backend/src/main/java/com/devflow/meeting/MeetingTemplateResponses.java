package com.devflow.meeting;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** What MeetingTemplateService takes and sends. */
public final class MeetingTemplateResponses {

    /** The project's templates, by name. canManage: the user may create, edit and delete them. */
    public record TemplateList(String projectId, List<Template> items, boolean canManage) {
    }

    /**
     * One template. startTime: "HH:mm" in timeZone, or null (the time is chosen when scheduling).
     * attendeeIds: the people invited when allMembers is false.
     */
    public record Template(String id, String projectId, String name, String purpose, String meetingType, String title,
            String agenda, List<AgendaItem> agendaItems, int durationMinutes, String repeat, String startTime,
            String timeZone, boolean allMembers, List<String> attendeeIds, String url, String createdBy,
            Instant createdAt, String updatedBy, Instant updatedAt, long version) {
    }

    /** POST and PUT body: every field (a PUT replaces the template). */
    public record TemplateRequest(String name, String purpose, String meetingType, String title, String agenda,
            List<Map<String, Object>> agendaItems, Integer durationMinutes, String repeat, String startTime,
            String timeZone, Boolean allMembers, List<String> attendeeIds, String url) {
    }

    private MeetingTemplateResponses() {
    }
}
