package com.devflow.meeting;

import com.devflow.activity.ActivityService;
import com.devflow.auth.AccessPolicy;
import com.devflow.auth.ProjectPermission;
import com.devflow.chat.ChatService;
import com.devflow.common.ConflictException;
import com.devflow.common.CurrentUser;
import com.devflow.common.Ids;
import com.devflow.common.NotFoundException;
import com.devflow.common.PatchBody;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.common.ValidationException;
import com.devflow.live.LiveUpdates;
import com.devflow.notification.NotificationService;
import com.devflow.notification.NotificationSubject;
import com.devflow.project.Project;
import com.devflow.project.ProjectRepository;
import com.devflow.project.ProjectService;
import com.devflow.sprint.Sprint;
import com.devflow.sprint.SprintRepository;
import com.devflow.user.User;
import com.devflow.user.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Scheduled meetings of a project. Whoever sees Meetings (meetings.view) sees the project's
 * meetings; whoever may schedule them (meetings.manage: everyone who works in the project, by
 * default) schedules, edits and cancels any of them. Meetings are cancelled as a whole series,
 * never deleted.
 *
 * Scheduling one posts it in the project group, records it in the activity feed and notifies the
 * people invited (meeting_invite; Settings > Notifications, "Meetings and calls"). Changing who is
 * invited notifies the people added; changing the time notifies everyone invited; cancelling
 * notifies everyone invited and posts in the project group. Reminders: MeetingReminders.
 */
@Service
public class MeetingService {

    static final String MANAGE_MESSAGE = "Only people who work in this project can schedule its meetings.";
    /** The longest range a project's meeting list covers, and the longest "upcoming" range. */
    static final Duration MAX_RANGE = Duration.ofDays(62);
    static final Duration MAX_UPCOMING = Duration.ofDays(14);
    /** The occurrences sent with a single meeting (after saving it, or opening it). */
    static final Duration NEXT_RANGE = Duration.ofDays(14);

    private static final DateTimeFormatter DAY_AND_TIME = DateTimeFormatter.ofPattern("EEE, MMM d 'at' h:mm a",
            Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);
    private static final DateTimeFormatter WEEKDAY = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH);

    private final MeetingRepository meetings;
    private final ProjectService projects;
    private final ProjectRepository projectRows;
    private final AccessPolicy access;
    private final ChatService chat;
    private final ActivityService activity;
    private final NotificationService notifications;
    private final LiveUpdates live;
    private final CurrentUser currentUser;
    private final TimeSource time;
    private final SprintRepository sprints;
    private final UserRepository users;

    public MeetingService(MeetingRepository meetings, ProjectService projects, ProjectRepository projectRows,
            AccessPolicy access, ChatService chat, ActivityService activity, NotificationService notifications,
            LiveUpdates live, CurrentUser currentUser, TimeSource time, SprintRepository sprints,
            UserRepository users) {
        this.users = users;
        this.sprints = sprints;
        this.meetings = meetings;
        this.projects = projects;
        this.projectRows = projectRows;
        this.access = access;
        this.chat = chat;
        this.activity = activity;
        this.notifications = notifications;
        this.live = live;
        this.currentUser = currentUser;
        this.time = time;
    }

    /** A range of time asked for: [from, to). */
    record Range(Instant from, Instant to) {
    }

    // ---------- Reading ----------

    /**
     * The project's meetings that have an occurrence in [from, to) (default: the next 14 days; at most
     * 62 days), each with those occurrences, by their first occurrence. Cancelled meetings aren't listed.
     */
    @Transactional(readOnly = true)
    public List<MeetingResponse> list(String projectId, String fromText, String toText) {
        Project project = projects.requireVisible(projectId, ProjectPermission.VIEW_MEETINGS);
        Range range = range(fromText, toText, MAX_RANGE);
        return withOccurrences(meetings.findActive(project.getId(), range.to()), Map.of(project.getId(), project),
                range);
    }

    /**
     * The signed-in user's meetings across the projects whose Meetings they see, with their
     * occurrences in [from, to) (default: the next 24 hours; at most 14 days): the dashboard's
     * "Today's meetings".
     */
    @Transactional(readOnly = true)
    public List<MeetingResponse> upcoming(String fromText, String toText) {
        Range range = range(fromText, toText, MAX_UPCOMING, Duration.ofDays(1));
        List<String> projectIds = projects.visibleProjectIds(ProjectPermission.VIEW_MEETINGS);
        if (projectIds.isEmpty()) {
            return List.of();
        }
        Map<String, Project> byId = projectRows.findAllById(projectIds).stream()
                .collect(Collectors.toMap(Project::getId, Function.identity()));
        String me = currentUser.id();
        List<Meeting> mine = meetings.findActiveIn(projectIds, range.to()).stream()
                .filter(meeting -> byId.containsKey(meeting.getProjectId())
                        && meeting.invites(me, byId.get(meeting.getProjectId()).getMemberIds()))
                .toList();
        return withOccurrences(mine, byId, range);
    }

    /** One meeting, with its occurrences in the next 14 days. Cancelled meetings too (they say so). */
    @Transactional(readOnly = true)
    public MeetingResponse get(String meetingId) {
        Meeting meeting = require(meetingId);
        Project project = projects.requireVisible(meeting.getProjectId(), ProjectPermission.VIEW_MEETINGS);
        return response(meeting, project);
    }

    // ---------- Changing ----------

    @Transactional
    public MeetingResponse create(String projectId, MeetingRequest request) {
        Project project = projects.require(projectId);
        access.requireModule(project, ProjectPermission.VIEW_MEETINGS);
        access.require(project, ProjectPermission.MANAGE_MEETINGS, MANAGE_MESSAGE);
        Instant now = time.now();
        MeetingValidator.Values values = new MeetingValidator.Values(Text.trim(request.title()),
                Text.trim(request.agenda()), MeetingValidator.parseInstant(request.startsAt()),
                MeetingValidator.parseZone(request.timeZone()),
                request.durationMinutes() == null ? 0 : request.durationMinutes(), Text.trim(request.repeat()),
                !Boolean.FALSE.equals(request.allMembers()), distinct(request.attendeeIds()),
                Text.trimToNull(request.url()),
                MeetingValidator.agendaInputs(request.agendaItems()),
                request.meetingType() == null ? MeetingTypes.GENERAL : Text.trim(request.meetingType()),
                Text.trimToNull(request.sprintId()));
        MeetingValidator.validate(values, request.startsAt(), true, now, project.getMemberIds(),
                sprintIdsOf(project)).throwIfAny();

        Meeting meeting = new Meeting(Ids.newId("mtg"), project.getId(), currentUser.id(), now);
        meeting.apply(values, now);
        meetings.saveAndFlush(meeting);

        String schedule = schedule(meeting);
        activity.recordForMeeting(project.getId(), meeting.getId(), "scheduled meeting", Text.truncate(meeting.getTitle(), 60),
                Text.truncate(schedule, 255));
        chat.postToProjectGroup(project.getId(), currentUser.user().getName() + " scheduled “" + meeting.getTitle()
                + "”\n" + capitalize(schedule) + "\n" + invitedText(meeting), joinUrl(meeting, project));
        notifyPeople(meeting, meeting.invitedIds(project.getMemberIds()), "invited you to", schedule);
        return announce(meeting, project);
    }

    /**
     * Changes any of title, agenda, agendaItems (the whole list, in its new order), startsAt, timeZone,
     * durationMinutes, repeat, allMembers, attendeeIds, url. {@code expectedVersion} (If-Match): refused
     * with 409 when the meeting has been saved since. Changing only the agenda notifies nobody (it's in
     * the activity feed and shows live).
     */
    @Transactional
    public MeetingResponse update(String meetingId, PatchBody changes, Long expectedVersion) {
        Meeting meeting = require(meetingId);
        Project project = projects.require(meeting.getProjectId());
        access.requireModule(project, ProjectPermission.VIEW_MEETINGS);
        access.require(project, ProjectPermission.MANAGE_MEETINGS, MANAGE_MESSAGE);
        requireOpen(meeting, project, expectedVersion);

        List<Map<String, Object>> sentAgenda = changes.objectList("agendaItems", null, item -> item);
        String startsAtText = changes.string("startsAt", meeting.getStartsAt().toString());
        Integer duration = changes.integer("durationMinutes", meeting.getDurationMinutes());
        MeetingValidator.Values values = new MeetingValidator.Values(
                Text.trim(changes.string("title", meeting.getTitle())),
                Text.trim(changes.string("agenda", meeting.getAgenda())),
                MeetingValidator.parseInstant(startsAtText),
                MeetingValidator.parseZone(changes.string("timeZone", meeting.getTimeZone())),
                duration == null ? 0 : duration,
                Text.trim(changes.string("repeat", meeting.getRepeat())),
                changes.bool("allMembers", meeting.isAllMembers()),
                distinct(changes.stringList("attendeeIds", meeting.getAttendeeIds())),
                Text.trimToNull(changes.string("url", meeting.getUrl())),
                sentAgenda == null
                        ? meeting.getAgendaItems().stream().map(MeetingValidator.AgendaInput::of).toList()
                        : MeetingValidator.agendaInputs(sentAgenda),
                Text.trim(changes.string("meetingType", meeting.getMeetingType())),
                Text.trimToNull(changes.string("sprintId", meeting.getSprintId())));
        boolean timeChanged = !Objects.equals(values.startsAt(), meeting.getStartsAt())
                || !Objects.equals(values.timeZone(), meeting.getTimeZone())
                || !Objects.equals(values.repeat(), meeting.getRepeat());
        MeetingValidator.validate(values, startsAtText, timeChanged, time.now(), project.getMemberIds(),
                sprintIdsOf(project)).throwIfAny();

        List<String> invitedBefore = meeting.invitedIds(project.getMemberIds());
        boolean moved = timeChanged || values.durationMinutes() != meeting.getDurationMinutes();
        Snapshot before = Snapshot.of(meeting);
        meeting.apply(values, time.now());
        meetings.saveAndFlush(meeting);

        String schedule = schedule(meeting);
        List<String> invitedNow = meeting.invitedIds(project.getMemberIds());
        activity.recordForMeeting(project.getId(), meeting.getId(), "updated meeting",
                Text.truncate(meeting.getTitle(), 60), changes(before, meeting, moved, invitedBefore, invitedNow));
        notifyPeople(meeting, invitedNow.stream().filter(id -> !invitedBefore.contains(id)).toList(),
                "invited you to", schedule);
        if (moved) {
            notifyPeople(meeting, invitedNow.stream().filter(invitedBefore::contains).toList(),
                    "changed the time of", schedule);
        }
        return announce(meeting, project);
    }

    /** Cancels the meeting, every occurrence of it. Cancelling a cancelled meeting changes nothing. */
    @Transactional
    public MeetingResponse cancel(String meetingId, Long expectedVersion) {
        Meeting meeting = require(meetingId);
        Project project = projects.require(meeting.getProjectId());
        access.requireModule(project, ProjectPermission.VIEW_MEETINGS);
        access.require(project, ProjectPermission.MANAGE_MEETINGS, MANAGE_MESSAGE);
        if (meeting.isCancelled()) {
            return response(meeting, project);
        }
        requireOpen(meeting, project, expectedVersion);

        meeting.cancel(currentUser.id(), time.now());
        meetings.saveAndFlush(meeting);
        activity.recordForMeeting(project.getId(), meeting.getId(), "cancelled meeting", Text.truncate(meeting.getTitle(), 60), null);
        chat.postToProjectGroup(project.getId(), currentUser.user().getName() + " cancelled “" + meeting.getTitle()
                + "”" + (meeting.repeatRule() == MeetingOccurrences.Repeat.NONE ? "." : ", every occurrence of it."),
                null);
        notifyPeople(meeting, meeting.invitedIds(project.getMemberIds()), "cancelled", schedule(meeting));
        return announce(meeting, project);
    }

    // ---------- What an edit changed (the history's "updated meeting" entry) ----------

    /** What an edit may change, as it was before it. */
    record Snapshot(String title, String agenda, List<AgendaItem> agendaItems, boolean allMembers, String url,
            String meetingType, String sprintId) {

        static Snapshot of(Meeting meeting) {
            return new Snapshot(meeting.getTitle(), meeting.getAgenda(), List.copyOf(meeting.getAgendaItems()),
                    meeting.isAllMembers(), meeting.getUrl(), meeting.getMeetingType(), meeting.getSprintId());
        }
    }

    /**
     * "renamed from “Prep”; moved to every Monday at 9:00 AM (Europe/Berlin) from Dec 7, 30 min; invited
     * Hana Kim; uninvited Leo Park; edited the agenda" (at most 255 characters), or null when nothing changed.
     */
    private String changes(Snapshot before, Meeting after, boolean moved, List<String> invitedBefore,
            List<String> invitedNow) {
        List<String> parts = new ArrayList<>();
        if (!before.title().equals(after.getTitle())) {
            parts.add("renamed from “" + Text.truncate(before.title(), 60) + "”");
        }
        if (moved) {
            parts.add("moved to " + schedule(after));
        }
        if (!before.meetingType().equals(after.getMeetingType())) {
            parts.add("made it a " + MeetingTypes.LABELS.getOrDefault(after.getMeetingType(), "meeting"));
        } else if (!Objects.equals(before.sprintId(), after.getSprintId())) {
            parts.add("changed the sprint");
        }
        if (before.allMembers() != after.isAllMembers() && after.isAllMembers()) {
            parts.add("invited everyone on the project");
        } else {
            List<String> added = invitedNow.stream().filter(id -> !invitedBefore.contains(id)).toList();
            List<String> removed = invitedBefore.stream().filter(id -> !invitedNow.contains(id)).toList();
            List<String> named = new ArrayList<>(added);
            named.addAll(removed);
            Map<String, User> byId = users.findAllByIdAsMap(named);
            if (!added.isEmpty()) {
                parts.add("invited " + names(added, byId));
            }
            if (!removed.isEmpty()) {
                parts.add("uninvited " + names(removed, byId));
            }
        }
        if (!before.agenda().equals(after.getAgenda()) || !before.agendaItems().equals(after.getAgendaItems())) {
            parts.add("edited the agenda");
        }
        if (!Objects.equals(before.url(), after.getUrl())) {
            parts.add(after.getUrl() == null ? "switched to the project's call link" : "changed the call link");
        }
        return parts.isEmpty() ? null : Text.truncate(String.join("; ", parts), 255);
    }

    /** "Hana Kim", "Hana Kim and Leo Park", "Hana Kim, Leo Park and 2 others". */
    private static String names(List<String> ids, Map<String, User> byId) {
        List<String> names = ids.stream()
                .map(id -> byId.containsKey(id) ? byId.get(id).getName() : "a former member")
                .toList();
        if (names.size() == 1) {
            return names.get(0);
        }
        if (names.size() == 2) {
            return names.get(0) + " and " + names.get(1);
        }
        if (names.size() == 3) {
            return names.get(0) + ", " + names.get(1) + " and " + names.get(2);
        }
        return names.get(0) + ", " + names.get(1) + " and " + (names.size() - 2) + " others";
    }

    // ---------- Helpers ----------

    private Meeting require(String meetingId) {
        return meetings.findById(meetingId).orElseThrow(() -> new NotFoundException("This meeting no longer exists."));
    }

    /** The project's sprints: the ones a Sprint Review can be about. */
    private List<String> sprintIdsOf(Project project) {
        return sprints.findByProjectIdOrderByStartDateDesc(project.getId()).stream().map(Sprint::getId).toList();
    }

    private void requireOpen(Meeting meeting, Project project, Long expectedVersion) {
        if (meeting.isCancelled()) {
            throw new ConflictException("“" + meeting.getTitle() + "” was cancelled, so it can’t be changed.");
        }
        if (expectedVersion != null && !expectedVersion.equals(meeting.getVersion())) {
            throw ConflictException.outdated("Someone changed “" + meeting.getTitle()
                    + "” after you opened it. Check it again before you save.", response(meeting, project));
        }
    }

    private MeetingResponse announce(Meeting meeting, Project project) {
        MeetingResponse saved = response(meeting, project);
        live.meetingSaved(saved);
        return saved;
    }

    private MeetingResponse response(Meeting meeting, Project project) {
        Instant now = time.now();
        List<Instant> next = meeting.isCancelled() ? List.of()
                : MeetingOccurrences.between(meeting.getStartsAt(), meeting.zone(), meeting.repeatRule(),
                        meeting.getDurationMinutes(), now, now.plus(NEXT_RANGE));
        return MeetingResponse.from(meeting, project.getMeetingUrl(), next);
    }

    private List<MeetingResponse> withOccurrences(List<Meeting> list, Map<String, Project> projectsById, Range range) {
        List<MeetingResponse> result = new ArrayList<>();
        for (Meeting meeting : list) {
            List<Instant> occurrences = MeetingOccurrences.between(meeting.getStartsAt(), meeting.zone(),
                    meeting.repeatRule(), meeting.getDurationMinutes(), range.from(), range.to());
            if (!occurrences.isEmpty()) {
                result.add(MeetingResponse.from(meeting,
                        projectsById.get(meeting.getProjectId()).getMeetingUrl(), occurrences));
            }
        }
        result.sort(Comparator.comparing((MeetingResponse meeting) -> meeting.occurrences().get(0))
                .thenComparing(MeetingResponse::title));
        return result;
    }

    private Range range(String fromText, String toText, Duration max) {
        return range(fromText, toText, max, NEXT_RANGE);
    }

    /** [from, to) from the query: ISO instants; from defaults to now, to to from + {@code fallback}. */
    private Range range(String fromText, String toText, Duration max, Duration fallback) {
        Instant from = fromText == null || fromText.isBlank() ? time.now() : MeetingValidator.parseInstant(fromText);
        if (from == null) {
            throw ValidationException.of("from", "Use a date and time like 2026-12-07T00:00:00Z.");
        }
        Instant to = toText == null || toText.isBlank() ? from.plus(fallback) : MeetingValidator.parseInstant(toText);
        if (to == null) {
            throw ValidationException.of("to", "Use a date and time like 2026-12-08T00:00:00Z.");
        }
        if (!to.isAfter(from)) {
            throw ValidationException.of("to", "The end of the range comes after its start.");
        }
        if (Duration.between(from, to).compareTo(max) > 0) {
            throw ValidationException.of("to", "Ask for at most " + max.toDays() + " days at a time.");
        }
        return new Range(from, to);
    }

    /** Notifies these people (not the signed-in user) about the meeting. */
    private void notifyPeople(Meeting meeting, List<String> userIds, String message, String schedule) {
        for (String userId : userIds) {
            notifications.notify(userId, "meeting_invite", meeting.getProjectId(), message,
                    Text.truncate(meeting.getTitle(), 60), Text.truncate(capitalize(schedule), 255),
                    NotificationSubject.meeting(meeting.getId()));
        }
    }

    private static String joinUrl(Meeting meeting, Project project) {
        String url = meeting.getUrl() != null ? meeting.getUrl() : project.getMeetingUrl();
        return MeetingLinks.isAllowed(url) ? url : null;
    }

    /**
     * When it is, in its own time zone: "on Mon, Dec 7 at 9:30 AM (Asia/Manila), 30 min",
     * "every weekday at 9:30 AM (Asia/Manila) from Dec 7, 15 min", "every Monday at ...".
     */
    static String schedule(Meeting meeting) {
        ZonedDateTime start = meeting.getStartsAt().atZone(meeting.zone());
        String zone = " (" + meeting.getTimeZone() + ")";
        String length = ", " + length(meeting.getDurationMinutes());
        return switch (meeting.repeatRule()) {
            case NONE -> "on " + DAY_AND_TIME.format(start) + zone + length;
            case WEEKDAYS -> "every weekday at " + TIME.format(start) + zone + " from " + DAY.format(start) + length;
            case WEEKLY -> "every " + WEEKDAY.format(start) + " at " + TIME.format(start) + zone + " from "
                    + DAY.format(start) + length;
        };
    }

    /** "45 min", "1 h", "1 h 30 min". */
    static String length(int minutes) {
        int hours = minutes / 60;
        int rest = minutes % 60;
        if (hours == 0) {
            return rest + " min";
        }
        return hours + " h" + (rest == 0 ? "" : " " + rest + " min");
    }

    private static String invitedText(Meeting meeting) {
        if (meeting.isAllMembers()) {
            return "Everyone on the project is invited.";
        }
        int count = meeting.getAttendeeIds().size();
        return count + (count == 1 ? " person is" : " people are") + " invited.";
    }

    private static String capitalize(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static List<String> distinct(List<String> ids) {
        if (ids == null) {
            return List.of();
        }
        Set<String> unique = new LinkedHashSet<>();
        ids.stream().map(Text::trimToNull).filter(Objects::nonNull).forEach(unique::add);
        return List.copyOf(unique);
    }
}
