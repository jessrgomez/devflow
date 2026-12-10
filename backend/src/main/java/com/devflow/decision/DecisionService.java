package com.devflow.decision;

import com.devflow.activity.ActivityService;
import com.devflow.auth.AccessPolicy;
import com.devflow.auth.ProjectPermission;
import com.devflow.common.ConflictException;
import com.devflow.common.CurrentUser;
import com.devflow.common.FieldErrors;
import com.devflow.common.Ids;
import com.devflow.common.Like;
import com.devflow.common.NotFoundException;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.common.ValidationException;
import com.devflow.decision.DecisionResponses.Decision;
import com.devflow.decision.DecisionResponses.DecisionList;
import com.devflow.decision.DecisionResponses.DecisionRequest;
import com.devflow.decision.DecisionResponses.Ref;
import com.devflow.decision.DecisionResponses.StatusRequest;
import com.devflow.decision.DecisionResponses.TaskRef;
import com.devflow.live.LiveUpdates;
import com.devflow.project.Project;
import com.devflow.project.ProjectService;
import com.devflow.task.TaskMeta;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Project Decision Log (project_decisions): every decision a project made, in one place.
 *
 *   GET  /api/projects/{projectId}/decisions   meetings.view: the decisions matching the filters
 *                                              (?q= &status= &source= &meetingId= &from= &to=)
 *   POST /api/projects/{projectId}/decisions   meetings.manage: record one
 *   GET  /api/decisions/{id}                   meetings.view
 *   PUT  /api/decisions/{id}                   meetings.manage: edit it (If-Match)
 *   POST /api/decisions/{id}/status            meetings.manage: active, superseded or reversed (If-Match)
 *
 * Entries also come from Minutes of Meeting: publishing minutes (MeetingMinutesService.publish) logs
 * each of their decisions here ({@link #syncFromMinutes}), and a later revision that removes one marks
 * its entry withdrawn. A minutes entry's text and date stay the minutes' own; its rationale, deciders,
 * links and status can be changed here. Nothing is ever deleted.
 *
 * Every check is made here, on the server; the frontend only hides what these refuse. Changes lock the
 * project's row first (numbering, and one change at a time per project's log), are in the activity feed
 * (type "meeting": only for people who see Meetings) and go out live ("meeting.decisions", without any
 * content: each page reloads with its own access). No notifications.
 */
@Service
public class DecisionService {

    static final int LIST_MAX = 500;
    static final int TITLE_MAX = 1000;
    static final int RATIONALE_MAX = 4000;
    static final int REASON_MAX = 1000;
    static final int DECIDERS_MAX = 50;
    static final int TASKS_MAX = 50;
    static final int QUERY_MAX = 200;
    static final String MANAGE_MESSAGE = "Only people who schedule this project’s meetings can change its decision log.";

    private static final Set<String> STATUSES = Set.of("active", "superseded", "reversed", "withdrawn");
    private static final Set<String> SOURCES = Set.of("manual", "minutes");
    private static final LocalDate EARLIEST = LocalDate.of(2000, 1, 1);
    /** The latest time zone (UTC+14): "today" anywhere is never after its today. */
    private static final ZoneOffset LATEST_ZONE = ZoneOffset.ofHours(14);
    private static final int ACTIVITY_TARGET_MAX = 60;
    private static final int ACTIVITY_DETAIL_MAX = 255;
    private static final int CHAIN_MAX = 1000;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH);

    private static final String SELECT = """
            select d.id, d.project_id, d.number, d.title, d.rationale, d.decided_on, d.decider_ids, d.source,
                   d.meeting_id, m.title as meeting_title, d.occurrence_date, d.minutes_id, d.minutes_revision,
                   d.status, d.status_reason, d.superseded_by, s.number as superseded_number,
                   s.title as superseded_title, d.status_changed_by, d.status_changed_at, d.recorded_by,
                   d.recorded_at, d.updated_by, d.updated_at, d.version
            from project_decisions d
            left join meetings m on m.id = d.meeting_id
            left join project_decisions s on s.id = d.superseded_by
            """;

    private final ProjectService projects;
    private final AccessPolicy access;
    private final ActivityService activity;
    private final LiveUpdates live;
    private final CurrentUser currentUser;
    private final TimeSource time;
    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    public DecisionService(ProjectService projects, AccessPolicy access, ActivityService activity, LiveUpdates live,
            CurrentUser currentUser, TimeSource time, JdbcTemplate jdbc, JsonMapper json) {
        this.projects = projects;
        this.access = access;
        this.activity = activity;
        this.live = live;
        this.currentUser = currentUser;
        this.time = time;
        this.jdbc = jdbc;
        this.json = json;
    }

    /** A row of project_decisions, with its meeting's title and the decision that replaced it. */
    private record Row(String id, String projectId, int number, String title, String rationale, LocalDate decidedOn,
            List<String> deciderIds, String source, String meetingId, String meetingTitle, LocalDate occurrenceDate,
            String minutesId, Integer minutesRevision, String status, String statusReason, String supersededBy,
            Integer supersededNumber, String supersededTitle, String statusChangedBy, Instant statusChangedAt,
            String recordedBy, Instant recordedAt, String updatedBy, Instant updatedAt, long version) {

        boolean fromMinutes() {
            return "minutes".equals(source);
        }

        boolean isWithdrawn() {
            return "withdrawn".equals(status);
        }
    }

    /** What the filters of the list ask for (all optional). */
    record Filters(String q, String status, String source, String meetingId, String from, String to) {
    }

    // ---------- Reading ----------

    /** The project's decisions matching the filters, newest decision first (at most LIST_MAX). */
    @Transactional(readOnly = true)
    public DecisionList list(String projectId, Filters filters) {
        Project project = projects.requireVisible(projectId, ProjectPermission.VIEW_MEETINGS);
        List<Object> args = new ArrayList<>();
        String where = where(project, filters, args);
        Integer total = jdbc.queryForObject("select count(*) from project_decisions d where " + where, Integer.class,
                args.toArray());
        List<Row> rows = jdbc.query(SELECT + " where " + where + " order by d.decided_on desc, d.number desc limit "
                + LIST_MAX, this::row, args.toArray());
        boolean canManage = canManage(project);
        Map<String, List<TaskRef>> links = new HashMap<>();
        Map<String, Integer> hidden = new HashMap<>();
        links(project, null, links, hidden);
        Map<String, List<Ref>> supersedes = supersedes(project.getId());
        List<Decision> items = rows.stream()
                .map(row -> response(row, canManage, links, hidden, supersedes))
                .toList();
        int count = total == null ? 0 : total;
        return new DecisionList(project.getId(), items, count, count > items.size(), canManage);
    }

    @Transactional(readOnly = true)
    public Decision get(String decisionId) {
        Row row = find(decisionId);
        Project project = projects.requireVisible(row.projectId(), ProjectPermission.VIEW_MEETINGS);
        return response(project, row);
    }

    /**
     * The log numbers of these decisions of the minutes (their latest published revision), in order: null
     * for a decision with no entry (yet). For the minutes' page, which links each decision to its entry.
     */
    @Transactional(readOnly = true)
    public List<Integer> numbersFor(String minutesId, List<String> decisions) {
        List<Logged> logged = new ArrayList<>(jdbc.query("select id, number, title, status from project_decisions"
                + " where minutes_id = ? and status <> 'withdrawn' order by number", this::logged, minutesId));
        List<Integer> numbers = new ArrayList<>();
        for (String text : decisions) {
            Logged match = logged.stream().filter(entry -> entry.title().equals(text)).findFirst().orElse(null);
            numbers.add(match == null ? null : match.number());
            logged.remove(match);
        }
        return numbers;
    }

    // ---------- Writing ----------

    @Transactional
    public Decision create(String projectId, DecisionRequest request) {
        Project project = requireManage(projectId);
        lockProject(project.getId());
        DecisionRequest in = request == null ? new DecisionRequest(null, null, null, null, null, null, null) : request;
        FieldErrors errors = new FieldErrors();
        String title = title(in.title(), errors);
        String rationale = text(in.rationale(), "rationale", RATIONALE_MAX,
                "Keep the rationale under " + RATIONALE_MAX + " characters.", errors);
        LocalDate decidedOn = decidedOn(in.decidedOn(), errors);
        List<String> deciders = deciders(in.deciderIds(), project, List.of(), errors);
        String meetingId = meeting(in.meetingId(), project, errors);
        Row replaced = null;
        String supersedesId = Text.trimToNull(in.supersedesId());
        if (supersedesId != null) {
            replaced = findInProject(supersedesId, project, true, "supersedesId", errors);
            if (replaced != null && !"active".equals(replaced.status())) {
                errors.add("supersedesId", "#" + replaced.number() + " is no longer active, so nothing can replace it.");
            }
        }
        List<String> taskIds = taskIds(in.taskIds(), project, errors);
        errors.throwIfAny();

        String id = Ids.newId("dec");
        int number = nextNumber(project.getId());
        LocalDateTime now = utc(time.now());
        jdbc.update("insert into project_decisions (id, project_id, number, title, rationale, decided_on, decider_ids,"
                + " source, meeting_id, recorded_by, recorded_at, updated_by, updated_at)"
                + " values (?, ?, ?, ?, ?, ?, ?, 'manual', ?, ?, ?, ?, ?)", id, project.getId(), number, title,
                rationale, decidedOn, json.writeValueAsString(deciders), meetingId, currentUser.id(), now,
                currentUser.id(), now);
        insertLinks(id, taskIds);
        activity.recordForMeeting(project.getId(), meetingId, "recorded decision", "#" + number,
                Text.truncate(title, ACTIVITY_DETAIL_MAX));
        if (replaced != null) {
            jdbc.update("update project_decisions set status = 'superseded', superseded_by = ?, status_reason = '',"
                    + " status_changed_by = ?, status_changed_at = ?, updated_by = ?, updated_at = ?,"
                    + " version = version + 1 where id = ?", id, currentUser.id(), now, currentUser.id(), now,
                    replaced.id());
            activity.recordForMeeting(project.getId(), replaced.meetingId(), "marked decision", "#" + replaced.number(),
                    "superseded by #" + number);
        }
        live.meetingDecisionsChanged(project.getId());
        return response(project, find(id));
    }

    @Transactional
    public Decision update(String decisionId, DecisionRequest request, Long expectedVersion) {
        Row peek = find(decisionId);
        Project project = requireManage(peek.projectId());
        lockProject(project.getId());
        Row row = lockedRow(decisionId, expectedVersion, project);
        if (row.isWithdrawn()) {
            throw new ConflictException("#" + row.number() + " was removed from its minutes, so it can’t be changed.");
        }
        DecisionRequest in = request == null ? new DecisionRequest(null, null, null, null, null, null, null) : request;
        FieldErrors errors = new FieldErrors();
        String title;
        LocalDate decidedOn;
        String meetingId;
        if (row.fromMinutes()) {
            // The minutes' own: corrected with a revision of the minutes, never here.
            String minutesNote = "This decision comes from the minutes of “" + Objects.requireNonNullElse(
                    row.meetingTitle(), "a meeting") + "”. Change it there, with a revision.";
            if (in.title() != null && !Text.trim(in.title()).equals(row.title())) {
                errors.add("title", minutesNote);
            }
            if (in.decidedOn() != null && !in.decidedOn().equals(row.decidedOn())) {
                errors.add("decidedOn", minutesNote);
            }
            if (in.meetingId() != null && !Text.trim(in.meetingId()).equals(Objects.requireNonNullElse(row.meetingId(), ""))) {
                errors.add("meetingId", minutesNote);
            }
            title = row.title();
            decidedOn = row.decidedOn();
            meetingId = row.meetingId();
        } else {
            title = title(in.title(), errors);
            decidedOn = decidedOn(in.decidedOn(), errors);
            meetingId = meeting(in.meetingId(), project, errors);
        }
        if (in.supersedesId() != null) {
            errors.add("supersedesId", "Mark the older decision as superseded instead.");
        }
        String rationale = text(in.rationale(), "rationale", RATIONALE_MAX,
                "Keep the rationale under " + RATIONALE_MAX + " characters.", errors);
        List<String> deciders = deciders(in.deciderIds(), project, row.deciderIds(), errors);
        List<String> taskIds = taskIds(in.taskIds(), project, errors);
        errors.throwIfAny();

        // Links the editor can't see (bugs, without Issues & Bugs) stay as they are.
        Set<String> kept = new LinkedHashSet<>(taskIds);
        if (!access.has(project, ProjectPermission.VIEW_BUGS)) {
            kept.addAll(jdbc.queryForList("select l.task_id from project_decision_links l join tasks t on t.id = l.task_id"
                    + " where l.decision_id = ? and t.type = ?", String.class, row.id(), TaskMeta.BUG));
        }
        LocalDateTime now = utc(time.now());
        jdbc.update("update project_decisions set title = ?, rationale = ?, decided_on = ?, decider_ids = ?,"
                + " meeting_id = ?, updated_by = ?, updated_at = ?, version = version + 1 where id = ?", title, rationale,
                decidedOn, json.writeValueAsString(deciders), meetingId, currentUser.id(), now, row.id());
        jdbc.update("delete from project_decision_links where decision_id = ?", row.id());
        insertLinks(row.id(), List.copyOf(kept));
        activity.recordForMeeting(project.getId(), meetingId, "edited decision", "#" + row.number(),
                Text.truncate(title, ACTIVITY_DETAIL_MAX));
        live.meetingDecisionsChanged(project.getId());
        return response(project, find(row.id()));
    }

    @Transactional
    public Decision changeStatus(String decisionId, StatusRequest request, Long expectedVersion) {
        Row peek = find(decisionId);
        Project project = requireManage(peek.projectId());
        lockProject(project.getId());
        Row row = lockedRow(decisionId, expectedVersion, project);
        if (row.isWithdrawn()) {
            throw new ConflictException("#" + row.number() + " was removed from its minutes: its status follows them.");
        }
        StatusRequest in = request == null ? new StatusRequest(null, null, null) : request;
        String status = Text.trim(in.status());
        FieldErrors errors = new FieldErrors();
        String reason = text(in.reason(), "reason", REASON_MAX, "Keep the reason under " + REASON_MAX + " characters.",
                errors);
        Row replacement = null;
        switch (status) {
            case "active" -> reason = "";
            case "reversed" -> {
                if (reason.isEmpty() && !errors.has("reason")) {
                    errors.add("reason", "Say why the decision was reversed.");
                }
            }
            case "superseded" -> {
                String replacementId = Text.trimToNull(in.supersededById());
                if (replacementId == null) {
                    errors.add("supersededById", "Choose the decision that replaced it.");
                } else if (replacementId.equals(row.id())) {
                    errors.add("supersededById", "A decision can’t replace itself.");
                } else {
                    replacement = findInProject(replacementId, project, false, "supersededById", errors);
                    if (replacement != null && replacement.isWithdrawn()) {
                        errors.add("supersededById", "#" + replacement.number() + " was removed from its minutes.");
                    } else if (replacement != null && replacesInTheEnd(replacement, row.id())) {
                        errors.add("supersededById", "#" + replacement.number() + " was itself replaced by #"
                                + row.number() + ".");
                    }
                }
            }
            case "withdrawn" -> errors.add("status", "Only the minutes withdraw a decision (by removing it).");
            default -> errors.add("status", "Choose active, superseded or reversed.");
        }
        errors.throwIfAny();
        String supersededBy = replacement == null ? null : replacement.id();
        if (status.equals(row.status()) && reason.equals(row.statusReason())
                && Objects.equals(supersededBy, row.supersededBy())) {
            throw new ConflictException("#" + row.number() + " is already " + status + ".");
        }

        LocalDateTime now = utc(time.now());
        jdbc.update("update project_decisions set status = ?, status_reason = ?, superseded_by = ?,"
                + " status_changed_by = ?, status_changed_at = ?, updated_by = ?, updated_at = ?, version = version + 1"
                + " where id = ?", status, reason, supersededBy, currentUser.id(), now, currentUser.id(), now, row.id());
        String detail = switch (status) {
            case "superseded" -> "superseded by #" + replacement.number();
            case "reversed" -> "reversed: " + Text.truncate(reason, ACTIVITY_DETAIL_MAX - 10);
            default -> "active again";
        };
        activity.recordForMeeting(project.getId(), row.meetingId(), "marked decision", "#" + row.number(), detail);
        live.meetingDecisionsChanged(project.getId());
        return response(project, find(row.id()));
    }

    /**
     * Brings the log in line with minutes just published (in MeetingMinutesService.publish, in the same
     * transaction, by whoever published them): each decision of the revision gets an entry (matched by its
     * text to the entries these minutes already have); an entry whose decision the revision no longer has
     * is withdrawn, and comes back (active) if a later revision has it again. A new entry is dated the day
     * the meeting met and decided by the minutes' attendees.
     */
    @Transactional
    public void syncFromMinutes(Project project, String meetingId, String meetingTitle, String minutesId,
            LocalDate date, int revision, List<String> decisions, List<String> attendeeIds) {
        lockProject(project.getId());
        List<Logged> unmatched = new ArrayList<>(jdbc.query("select id, number, title, status from project_decisions"
                + " where minutes_id = ? order by number for update", this::logged, minutesId));
        List<String> added = new ArrayList<>();
        List<Logged> restored = new ArrayList<>();
        for (String text : decisions) {
            Logged match = unmatched.stream().filter(entry -> entry.title().equals(text) && !entry.isWithdrawn())
                    .findFirst()
                    .orElseGet(() -> unmatched.stream().filter(entry -> entry.title().equals(text)).findFirst()
                            .orElse(null));
            if (match == null) {
                added.add(text);
            } else {
                unmatched.remove(match);
                if (match.isWithdrawn()) {
                    restored.add(match);
                }
            }
        }
        List<Logged> withdrawn = unmatched.stream().filter(entry -> !entry.isWithdrawn()).toList();
        if (added.isEmpty() && restored.isEmpty() && withdrawn.isEmpty()) {
            return;
        }

        LocalDateTime now = utc(time.now());
        String me = currentUser.id();
        String deciders = json.writeValueAsString(attendeeIds.stream().distinct().limit(DECIDERS_MAX).toList());
        for (String text : added) {
            jdbc.update("insert into project_decisions (id, project_id, number, title, decided_on, decider_ids, source,"
                    + " meeting_id, occurrence_date, minutes_id, minutes_revision, recorded_by, recorded_at, updated_by,"
                    + " updated_at) values (?, ?, ?, ?, ?, ?, 'minutes', ?, ?, ?, ?, ?, ?, ?, ?)", Ids.newId("dec"),
                    project.getId(), nextNumber(project.getId()), Text.truncate(text, TITLE_MAX), date, deciders,
                    meetingId, date, minutesId, revision, me, now, me, now);
        }
        for (Logged entry : restored) {
            jdbc.update("update project_decisions set status = 'active', status_reason = '', superseded_by = null,"
                    + " status_changed_by = ?, status_changed_at = ?, updated_by = ?, updated_at = ?,"
                    + " version = version + 1 where id = ?", me, now, me, now, entry.id());
        }
        for (Logged entry : withdrawn) {
            jdbc.update("update project_decisions set status = 'withdrawn', status_reason = ?, status_changed_by = ?,"
                    + " status_changed_at = ?, updated_by = ?, updated_at = ?, version = version + 1 where id = ?",
                    "Removed in revision " + revision + " of the minutes.", me, now, me, now, entry.id());
        }

        String target = Text.truncate(meetingTitle, ACTIVITY_TARGET_MAX);
        String day = DAY.format(date);
        int logged = added.size() + restored.size();
        if (logged > 0) {
            activity.recordForMeeting(project.getId(), meetingId,
                    logged == 1 ? "logged a decision from the minutes of" : "logged " + logged
                            + " decisions from the minutes of", target, day);
        }
        if (!withdrawn.isEmpty()) {
            activity.recordForMeeting(project.getId(), meetingId,
                    withdrawn.size() == 1 ? "withdrew a decision removed from the minutes of" : "withdrew "
                            + withdrawn.size() + " decisions removed from the minutes of", target, day);
        }
        live.meetingDecisionsChanged(project.getId());
    }

    // ---------- Access ----------

    private boolean canManage(Project project) {
        return access.has(project, ProjectPermission.MANAGE_MEETINGS);
    }

    /** Changing the log: the project, Meetings in it, and meetings.manage (403 / 404 otherwise). */
    private Project requireManage(String projectId) {
        Project project = projects.require(projectId);
        access.requireModule(project, ProjectPermission.VIEW_MEETINGS);
        access.require(project, ProjectPermission.MANAGE_MEETINGS, MANAGE_MESSAGE);
        return project;
    }

    /** Locks the project's row: numbering, and one change to its log at a time. */
    private void lockProject(String projectId) {
        jdbc.queryForList("select id from projects where id = ? for update", String.class, projectId);
    }

    /** The decision, locked, at the version the client edited (409 with the current one otherwise). */
    private Row lockedRow(String decisionId, Long expectedVersion, Project project) {
        jdbc.queryForList("select id from project_decisions where id = ? for update", String.class, decisionId);
        Row row = find(decisionId);
        if (expectedVersion == null) {
            throw ValidationException.of("If-Match", "Send the version of the decision you loaded (If-Match).");
        }
        if (expectedVersion != row.version()) {
            throw ConflictException.outdated("Someone else changed this decision meanwhile. Load the latest version.",
                    response(project, row));
        }
        return row;
    }

    // ---------- Validation ----------

    private static String title(String value, FieldErrors errors) {
        String title = Text.trim(value);
        if (title.isEmpty()) {
            errors.add("title", "Say what was decided.");
        } else if (title.length() > TITLE_MAX) {
            errors.add("title", "Keep the decision under " + TITLE_MAX + " characters.");
        }
        return title;
    }

    private static String text(String value, String field, int max, String tooLong, FieldErrors errors) {
        String text = Text.trim(value);
        if (text.length() > max) {
            errors.add(field, tooLong);
        }
        return text;
    }

    private LocalDate decidedOn(LocalDate value, FieldErrors errors) {
        if (value == null) {
            errors.add("decidedOn", "Choose the date it was decided.");
        } else if (value.isBefore(EARLIEST)) {
            errors.add("decidedOn", "Choose a date after 2000.");
        } else if (value.isAfter(LocalDate.ofInstant(time.now(), LATEST_ZONE))) {
            errors.add("decidedOn", "A decision can’t be dated in the future.");
        }
        return value;
    }

    /** Project members (and people the decision already names, who may have left since). */
    private static List<String> deciders(List<String> ids, Project project, List<String> already, FieldErrors errors) {
        Set<String> allowed = new HashSet<>(project.getMemberIds());
        allowed.addAll(already);
        Set<String> chosen = new LinkedHashSet<>();
        for (String id : ids == null ? List.<String>of() : ids) {
            String clean = Text.trimToNull(id);
            if (clean == null) {
                continue;
            }
            if (!allowed.contains(clean)) {
                errors.add("deciderIds", "Choose people on this project.");
                return List.of();
            }
            chosen.add(clean);
        }
        if (chosen.size() > DECIDERS_MAX) {
            errors.add("deciderIds", "Choose at most " + DECIDERS_MAX + " people.");
        }
        return List.copyOf(chosen);
    }

    /** A meeting of the project (manual entries may name the meeting where it was decided), or null. */
    private String meeting(String value, Project project, FieldErrors errors) {
        String id = Text.trimToNull(value);
        if (id == null) {
            return null;
        }
        List<String> found = jdbc.queryForList("select project_id from meetings where id = ?", String.class, id);
        if (found.isEmpty() || !found.get(0).equals(project.getId())) {
            errors.add("meetingId", "Choose a meeting of " + project.getName() + ".");
            return null;
        }
        return id;
    }

    /**
     * Tasks, stories and bugs of the project the user can see (a bug needs Issues & Bugs). Work of
     * another project they can see is a 400; anything they can't see is a 404, as if it didn't exist.
     */
    private List<String> taskIds(List<String> ids, Project project, FieldErrors errors) {
        Set<String> chosen = new LinkedHashSet<>();
        for (String id : ids == null ? List.<String>of() : ids) {
            String clean = Text.trimToNull(id);
            if (clean != null) {
                chosen.add(clean);
            }
        }
        if (chosen.isEmpty()) {
            return List.of();
        }
        if (chosen.size() > TASKS_MAX) {
            errors.add("taskIds", "Link at most " + TASKS_MAX + " tasks or bugs.");
            return List.of();
        }
        String marks = String.join(", ", java.util.Collections.nCopies(chosen.size(), "?"));
        Map<String, String[]> found = new HashMap<>();
        jdbc.query("select id, project_id, type from tasks where id in (" + marks + ")", (RowCallbackHandler) rs ->
                found.put(rs.getString("id"), new String[] {rs.getString("project_id"), rs.getString("type")}),
                chosen.toArray());
        boolean seesBugs = access.has(project, ProjectPermission.VIEW_BUGS);
        for (String id : chosen) {
            String[] task = found.get(id);
            if (task == null) {
                throw new NotFoundException("One of these tasks or bugs doesn’t exist, or you can’t see it.");
            }
            boolean bug = TaskMeta.BUG.equals(task[1]);
            if (!task[0].equals(project.getId())) {
                Project other = projects.require(task[0]);
                if (!access.canView(other) || (bug && !access.has(other, ProjectPermission.VIEW_BUGS))) {
                    throw new NotFoundException("One of these tasks or bugs doesn’t exist, or you can’t see it.");
                }
                errors.add("taskIds", "Link work from " + project.getName() + " only.");
                return List.of();
            }
            if (bug && !seesBugs) {
                throw new NotFoundException("One of these tasks or bugs doesn’t exist, or you can’t see it.");
            }
        }
        return List.copyOf(chosen);
    }

    /** Another decision of the project (a 400 on the field when there's none: ids of other projects included). */
    private Row findInProject(String decisionId, Project project, boolean lock, String field, FieldErrors errors) {
        if (lock) {
            jdbc.queryForList("select id from project_decisions where id = ? for update", String.class, decisionId);
        }
        Row row = jdbc.query(SELECT + " where d.id = ?", this::row, decisionId).stream().findFirst().orElse(null);
        if (row == null || !row.projectId().equals(project.getId())) {
            errors.add(field, "Choose a decision of " + project.getName() + ".");
            return null;
        }
        return row;
    }

    /** Whether following "superseded by" from this decision reaches that one (a loop if it replaced it). */
    private boolean replacesInTheEnd(Row from, String targetId) {
        String next = from.supersededBy();
        Set<String> seen = new HashSet<>();
        while (next != null && seen.size() < CHAIN_MAX && seen.add(next)) {
            if (next.equals(targetId)) {
                return true;
            }
            List<String> up = jdbc.queryForList("select superseded_by from project_decisions where id = ?",
                    String.class, next);
            next = up.isEmpty() ? null : up.get(0);
        }
        return false;
    }

    /** The WHERE clause of the list (whitelisted values; the user's text only as bound values). */
    private static String where(Project project, Filters filters, List<Object> args) {
        Filters in = filters == null ? new Filters(null, null, null, null, null, null) : filters;
        List<String> clauses = new ArrayList<>();
        clauses.add("d.project_id = ?");
        args.add(project.getId());
        FieldErrors errors = new FieldErrors();
        String q = Text.trimToNull(in.q());
        if (q != null) {
            if (q.length() > QUERY_MAX) {
                errors.add("q", "Search for at most " + QUERY_MAX + " characters.");
            } else {
                clauses.add("(lower(d.title) like ? escape '!' or lower(d.rationale) like ? escape '!')");
                args.add(Like.contains(q));
                args.add(Like.contains(q));
            }
        }
        List<String> statuses = values(in.status());
        if (!statuses.isEmpty()) {
            if (!STATUSES.containsAll(statuses)) {
                errors.add("status", "Choose active, superseded, reversed or withdrawn.");
            } else {
                clauses.add("d.status in (" + String.join(", ", java.util.Collections.nCopies(statuses.size(), "?")) + ")");
                args.addAll(statuses);
            }
        }
        String source = Text.trimToNull(in.source());
        if (source != null) {
            if (!SOURCES.contains(source)) {
                errors.add("source", "Choose manual or minutes.");
            } else {
                clauses.add("d.source = ?");
                args.add(source);
            }
        }
        String meetingId = Text.trimToNull(in.meetingId());
        if (meetingId != null) {
            clauses.add("d.meeting_id = ?");
            args.add(meetingId);
        }
        LocalDate from = date(in.from(), "from", errors);
        LocalDate to = date(in.to(), "to", errors);
        if (from != null) {
            clauses.add("d.decided_on >= ?");
            args.add(from);
        }
        if (to != null) {
            clauses.add("d.decided_on <= ?");
            args.add(to);
        }
        if (from != null && to != null && to.isBefore(from)) {
            errors.add("to", "The end date can’t be before the start date.");
        }
        errors.throwIfAny();
        return String.join(" and ", clauses);
    }

    private static List<String> values(String text) {
        String clean = Text.trimToNull(text);
        if (clean == null) {
            return List.of();
        }
        return Arrays.stream(clean.split(",")).map(Text::trimToNull).filter(Objects::nonNull).distinct().toList();
    }

    private static LocalDate date(String text, String field, FieldErrors errors) {
        String clean = Text.trimToNull(text);
        if (clean == null) {
            return null;
        }
        try {
            return LocalDate.parse(clean);
        } catch (DateTimeParseException e) {
            errors.add(field, "Use a date like 2026-12-09.");
            return null;
        }
    }

    // ---------- Storage ----------

    private int nextNumber(String projectId) {
        Integer max = jdbc.queryForObject("select coalesce(max(number), 0) from project_decisions where project_id = ?",
                Integer.class, projectId);
        return (max == null ? 0 : max) + 1;
    }

    private void insertLinks(String decisionId, List<String> taskIds) {
        for (String taskId : taskIds) {
            jdbc.update("insert into project_decision_links (decision_id, task_id) values (?, ?)", decisionId, taskId);
        }
    }

    private Row find(String decisionId) {
        return jdbc.query(SELECT + " where d.id = ?", this::row, decisionId).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("This decision doesn’t exist."));
    }

    /** An entry of minutes being synced. */
    private record Logged(String id, int number, String title, String status) {
        boolean isWithdrawn() {
            return "withdrawn".equals(status);
        }
    }

    private Logged logged(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Logged(rs.getString("id"), rs.getInt("number"), rs.getString("title"), rs.getString("status"));
    }

    private Row row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        int supersededNumber = rs.getInt("superseded_number");
        Integer supersededNo = rs.wasNull() ? null : supersededNumber;
        int revision = rs.getInt("minutes_revision");
        Integer minutesRevision = rs.wasNull() ? null : revision;
        return new Row(rs.getString("id"), rs.getString("project_id"), rs.getInt("number"), rs.getString("title"),
                rs.getString("rationale"), rs.getObject("decided_on", LocalDate.class), ids(rs.getString("decider_ids")),
                rs.getString("source"), rs.getString("meeting_id"), rs.getString("meeting_title"),
                rs.getObject("occurrence_date", LocalDate.class), rs.getString("minutes_id"), minutesRevision,
                rs.getString("status"), rs.getString("status_reason"), rs.getString("superseded_by"), supersededNo,
                rs.getString("superseded_title"), rs.getString("status_changed_by"),
                instant(rs.getObject("status_changed_at", LocalDateTime.class)), rs.getString("recorded_by"),
                instant(rs.getObject("recorded_at", LocalDateTime.class)), rs.getString("updated_by"),
                instant(rs.getObject("updated_at", LocalDateTime.class)), rs.getLong("version"));
    }

    private List<String> ids(String text) {
        return text == null ? List.of() : List.of(json.readValue(text, String[].class));
    }

    // ---------- Responses ----------

    private Decision response(Project project, Row row) {
        Map<String, List<TaskRef>> links = new HashMap<>();
        Map<String, Integer> hidden = new HashMap<>();
        links(project, row.id(), links, hidden);
        return response(row, canManage(project), links, hidden, supersedes(project.getId()));
    }

    private static Decision response(Row row, boolean canManage, Map<String, List<TaskRef>> links,
            Map<String, Integer> hidden, Map<String, List<Ref>> supersedes) {
        boolean canEdit = canManage && !row.isWithdrawn();
        Ref supersededBy = row.supersededBy() == null || row.supersededNumber() == null ? null
                : new Ref(row.supersededBy(), row.supersededNumber(), row.supersededTitle());
        return new Decision(row.id(), row.projectId(), row.number(), row.title(), row.rationale(), row.decidedOn(),
                row.deciderIds(), row.source(), row.meetingId(), row.meetingTitle(), row.occurrenceDate(),
                row.minutesId(), row.minutesRevision(), row.status(), row.statusReason(), supersededBy,
                supersedes.getOrDefault(row.id(), List.of()), links.getOrDefault(row.id(), List.of()),
                hidden.getOrDefault(row.id(), 0), row.recordedBy(), row.recordedAt(), row.updatedBy(), row.updatedAt(),
                row.statusChangedBy(), row.statusChangedAt(), row.version(), canEdit, canEdit && !row.fromMinutes());
    }

    /**
     * The linked work of the project's decisions (or of one), by decision: what the signed-in user can see,
     * and how many linked bugs they can't (no Issues & Bugs). One query for the whole list.
     */
    private void links(Project project, String decisionId, Map<String, List<TaskRef>> links,
            Map<String, Integer> hidden) {
        boolean seesBugs = access.has(project, ProjectPermission.VIEW_BUGS);
        List<Object> args = new ArrayList<>(List.of(project.getId()));
        if (decisionId != null) {
            args.add(decisionId);
        }
        jdbc.query("select l.decision_id, t.id, t.task_key, t.title, t.type, t.status, b.status as bug_status"
                + " from project_decision_links l join project_decisions d on d.id = l.decision_id"
                + " join tasks t on t.id = l.task_id left join bug_details b on b.task_id = t.id"
                + " where d.project_id = ?" + (decisionId == null ? "" : " and d.id = ?") + " order by t.task_number",
                (RowCallbackHandler) rs -> {
                    String decision = rs.getString("decision_id");
                    boolean bug = TaskMeta.BUG.equals(rs.getString("type"));
                    if (bug && !seesBugs) {
                        hidden.merge(decision, 1, Integer::sum);
                        return;
                    }
                    links.computeIfAbsent(decision, key -> new ArrayList<>()).add(new TaskRef(rs.getString("id"),
                            rs.getString("task_key"), rs.getString("title"), rs.getString("type"),
                            bug && rs.getString("bug_status") != null ? rs.getString("bug_status")
                                    : rs.getString("status")));
                }, args.toArray());
    }

    /** The decisions each decision replaced, by the replacing decision's id. */
    private Map<String, List<Ref>> supersedes(String projectId) {
        Map<String, List<Ref>> result = new HashMap<>();
        jdbc.query("select id, number, title, superseded_by from project_decisions where project_id = ?"
                + " and superseded_by is not null and status = 'superseded' order by number", (RowCallbackHandler) rs ->
                result.computeIfAbsent(rs.getString("superseded_by"), key -> new ArrayList<>())
                        .add(new Ref(rs.getString("id"), rs.getInt("number"), rs.getString("title"))), projectId);
        return result;
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant instant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
