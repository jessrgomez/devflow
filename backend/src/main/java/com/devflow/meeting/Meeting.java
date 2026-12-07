package com.devflow.meeting;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * A scheduled meeting of a project (meetings). Its first start is stored in UTC with the creator's
 * time zone, which is what repeats follow (MeetingOccurrences). Meetings are cancelled, never deleted.
 */
@Entity
@Table(name = "meetings")
public class Meeting {

    @Id
    private String id;

    @Column(name = "project_id")
    private String projectId;

    private String title;

    /** Free text, shown as the meeting's "Description" (the agenda's topics are agendaItems). */
    private String agenda;

    @Column(name = "starts_at")
    private Instant startsAt;

    @Column(name = "time_zone")
    private String timeZone;

    @Column(name = "duration_minutes")
    private int durationMinutes;

    @Column(name = "repeat_rule")
    private String repeat;

    @Column(name = "all_members")
    private boolean allMembers;

    /** The people invited when it isn't for the whole project, in the order they were chosen. */
    @ElementCollection
    @CollectionTable(name = "meeting_attendees", joinColumns = @JoinColumn(name = "meeting_id"))
    @OrderColumn(name = "position")
    @Column(name = "user_id")
    private List<String> attendeeIds = new ArrayList<>();

    /** The agenda's topics in the order shown; saved as a whole list with the meeting. */
    @ElementCollection
    @CollectionTable(name = "meeting_agenda_items", joinColumns = @JoinColumn(name = "meeting_id"))
    @OrderColumn(name = "position")
    private List<AgendaItem> agendaItems = new ArrayList<>();

    /** Null: the project's call link. */
    private String url;

    /** general, standup, bug_review or sprint_review (MeetingTypes). */
    @Column(name = "meeting_type")
    private String meetingType = MeetingTypes.GENERAL;

    /** The sprint a Sprint Review is about; null for other types. */
    @Column(name = "sprint_id")
    private String sprintId;

    @Column(name = "created_by")
    private String createdBy;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancelled_by")
    private String cancelledBy;

    @Version
    private Long version;

    protected Meeting() {
    }

    Meeting(String id, String projectId, String createdBy, Instant createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    void apply(MeetingValidator.Values values, Instant now) {
        title = values.title();
        agenda = values.agenda();
        startsAt = values.startsAt();
        timeZone = values.timeZone();
        durationMinutes = values.durationMinutes();
        repeat = values.repeat();
        allMembers = values.allMembers();
        attendeeIds = new ArrayList<>(values.allMembers() ? List.of() : values.attendeeIds());
        List<AgendaItem> agenda = values.agendaItems().stream()
                .map(item -> new AgendaItem(item.title(), item.description(), item.durationMinutes()))
                .toList();
        if (!agenda.equals(agendaItems)) { // unchanged: its rows aren't rewritten
            agendaItems = new ArrayList<>(agenda);
        }
        url = values.url();
        // Changing the type keeps the agenda (above, only what was sent) and what the old type recorded.
        meetingType = values.meetingType();
        sprintId = MeetingTypes.SPRINT_REVIEW.equals(meetingType) ? values.sprintId() : null;
        updatedAt = now;
    }

    public boolean isOfType(String type) {
        return type.equals(meetingType);
    }

    public String getMeetingType() {
        return meetingType;
    }

    public String getSprintId() {
        return sprintId;
    }

    void cancel(String userId, Instant now) {
        cancelledAt = now;
        cancelledBy = userId;
        updatedAt = now;
    }

    public boolean isCancelled() {
        return cancelledAt != null;
    }

    public MeetingOccurrences.Repeat repeatRule() {
        return MeetingOccurrences.Repeat.fromValue(repeat).orElse(MeetingOccurrences.Repeat.NONE);
    }

    public ZoneId zone() {
        return ZoneId.of(timeZone);
    }

    /** Is this person invited? With allMembers, everyone on the project ({@code memberIds}) is. */
    public boolean invites(String userId, List<String> memberIds) {
        return allMembers ? memberIds.contains(userId) : attendeeIds.contains(userId);
    }

    /** The people invited now. */
    public List<String> invitedIds(List<String> memberIds) {
        return allMembers ? List.copyOf(memberIds) : attendeeIds.stream().filter(memberIds::contains).toList();
    }

    public String getId() {
        return id;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getTitle() {
        return title;
    }

    public String getAgenda() {
        return agenda;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public String getTimeZone() {
        return timeZone;
    }

    public int getDurationMinutes() {
        return durationMinutes;
    }

    public String getRepeat() {
        return repeat;
    }

    public boolean isAllMembers() {
        return allMembers;
    }

    public List<String> getAttendeeIds() {
        return List.copyOf(attendeeIds);
    }

    public List<AgendaItem> getAgendaItems() {
        return List.copyOf(agendaItems);
    }

    public String getUrl() {
        return url;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public String getCancelledBy() {
        return cancelledBy;
    }

    public Long getVersion() {
        return version;
    }
}
