package com.devflow.meeting;

import com.devflow.activity.ActivityService;
import com.devflow.auth.ProjectPermission;
import com.devflow.common.ConflictException;
import com.devflow.common.FieldErrors;
import com.devflow.common.ForbiddenException;
import com.devflow.common.Ids;
import com.devflow.common.NotFoundException;
import com.devflow.common.PatchBody;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.common.ValidationException;
import com.devflow.live.LiveUpdates;
import com.devflow.meeting.MeetingWorkflows.Context;
import com.devflow.meeting.StandupResponses.Blocker;
import com.devflow.meeting.StandupResponses.BlockerRequest;
import com.devflow.meeting.StandupResponses.Standup;
import com.devflow.meeting.StandupResponses.Summary;
import com.devflow.meeting.StandupResponses.TaskRef;
import com.devflow.meeting.StandupResponses.Update;
import com.devflow.meeting.StandupResponses.UpdateRequest;
import com.devflow.notification.NotificationService;
import com.devflow.notification.NotificationSubject;
import com.devflow.task.Task;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Daily Standup: each participant's update for a standup day (yesterday, today, notes on dependencies,
 * "I need help", and the real tasks they name), the blockers reported, and the organizer's summary.
 *
 *   GET   /api/meetings/{id}/standup?date=          meetings.view: the day (default: the latest up to today)
 *   PUT   /api/meetings/{id}/standup/{date}/mine    meetings.participate + invited: post or edit your own update
 *   POST  /api/meetings/{id}/standup/{date}/blockers  meetings.participate + invited: report a blocker
 *   PATCH /api/standup-blockers/{blockerId}         its reporter, who's responsible for it, or meetings.manage
 *
 * A weekday standup gets new updates each day: an update belongs to a standup day (in the meeting's
 * own time zone), one per person per day (the database refuses a second). Updates can be posted for
 * the standup's last 14 days up to today. Naming a task never changes it (its status shown is the
 * task's own). Updates and blockers are seen by the participants, the organizer and whoever may
 * schedule meetings; everyone else who sees Meetings gets the counts. Changes are in the activity feed
 * and go out live ("meeting.workflow"); the person made responsible for a blocker is notified.
 */
@Service
public class StandupService {

    static final int TEXT_MAX = 2000;
    static final int BLOCKER_MAX = 1000;
    static final int TASKS_MAX = 20;
    static final int DAYS_SHOWN = 14;
    static final String NOT_INVITED = "Only the people invited to this standup post updates and blockers in it.";

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH);

    private static final String TASK_COLUMNS = """
            t.id as ref_id, t.task_key, t.title as task_title, t.type as task_type, t.status as task_status,
            t.assignee_id as task_assignee, b.status as bug_status""";

    private final MeetingWorkflows workflows;
    private final ActivityService activity;
    private final NotificationService notifications;
    private final LiveUpdates live;
    private final TimeSource time;
    private final JdbcTemplate jdbc;

    public StandupService(MeetingWorkflows workflows, ActivityService activity, NotificationService notifications,
            LiveUpdates live, TimeSource time, JdbcTemplate jdbc) {
        this.workflows = workflows;
        this.activity = activity;
        this.notifications = notifications;
        this.live = live;
        this.time = time;
        this.jdbc = jdbc;
    }

    // ---------- Reading ----------

    @Transactional(readOnly = true)
    public Standup get(String meetingId, String dateText) {
        Context context = workflows.read(meetingId, MeetingTypes.STANDUP);
        List<LocalDate> days = recentDays(context.meeting());
        LocalDate date = MeetingWorkflows.parseDate(dateText, "date", "Use a date like 2026-12-07.");
        if (date == null) {
            date = days.isEmpty() ? firstDay(context.meeting()) : days.get(0);
        } else if (!days.contains(date) && !(days.isEmpty() && date.equals(firstDay(context.meeting())))) {
            throw ValidationException.of("date", "Choose one of this standup’s days (its last " + DAYS_SHOWN
                    + ", up to today).");
        }
        return standup(context, date, days);
    }

    // ---------- Your own update ----------

    /** Posts or edits the signed-in user's update for the day. If-Match: the update's version (optional). */
    @Transactional
    public Standup saveMine(String meetingId, String dateText, UpdateRequest request, Long expectedVersion) {
        Context context = workflows.change(meetingId, MeetingTypes.STANDUP);
        workflows.requireParticipant(context, NOT_INVITED);
        List<LocalDate> days = recentDays(context.meeting());
        LocalDate date = requireOpenDay(dateText, days);
        UpdateRequest body = request == null ? new UpdateRequest(null, null, null, null, null, null) : request;

        String yesterday = Text.trim(body.yesterday());
        String today = Text.trim(body.today());
        String notes = Text.trim(body.notes());
        FieldErrors errors = new FieldErrors();
        checkLength(errors, "yesterday", yesterday, TEXT_MAX);
        checkLength(errors, "today", today, TEXT_MAX);
        checkLength(errors, "notes", notes, TEXT_MAX);
        errors.throwIfAny();
        List<Task> completed = workflows.requireTasks(body.completedTaskIds(), context.project(), "completedTaskIds",
                TASKS_MAX);
        List<Task> planned = workflows.requireTasks(body.todayTaskIds(), context.project(), "todayTaskIds", TASKS_MAX);
        if (yesterday.isEmpty() && today.isEmpty() && completed.isEmpty() && planned.isEmpty()) {
            throw ValidationException.of("today", "Say what you did yesterday or what you’ll do today.");
        }

        String me = workflows.me();
        LocalDateTime now = MeetingWorkflows.utc(time.now());
        // A locking read: the latest committed update (a plain read may see an older snapshot).
        List<Map<String, Object>> existing = jdbc.queryForList("select id, version from standup_updates"
                + " where meeting_id = ? and occurrence_date = ? and user_id = ? for update", context.meeting().getId(),
                date, me);
        String updateId;
        if (existing.isEmpty()) {
            updateId = Ids.newId("su");
            jdbc.update("insert into standup_updates (id, meeting_id, occurrence_date, user_id, yesterday, today, notes,"
                    + " needs_help, submitted_at, updated_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", updateId,
                    context.meeting().getId(), date, me, yesterday, today, notes, Boolean.TRUE.equals(body.needsHelp()),
                    now, now);
        } else {
            updateId = (String) existing.get(0).get("id");
            long version = ((Number) existing.get(0).get("version")).longValue();
            if (expectedVersion != null && expectedVersion != version) {
                throw ConflictException.outdated("Your update was changed somewhere else after you opened it. Check it"
                        + " again before you save.", standup(context, date, days));
            }
            jdbc.update("update standup_updates set yesterday = ?, today = ?, notes = ?, needs_help = ?, updated_at = ?,"
                    + " version = version + 1 where id = ?", yesterday, today, notes,
                    Boolean.TRUE.equals(body.needsHelp()), now, updateId);
            jdbc.update("delete from standup_update_tasks where update_id = ?", updateId);
        }
        List<Object[]> named = new ArrayList<>();
        completed.forEach(task -> named.add(new Object[] {updateId, "completed", task.getId()}));
        planned.forEach(task -> named.add(new Object[] {updateId, "today", task.getId()}));
        if (!named.isEmpty()) {
            jdbc.batchUpdate("insert into standup_update_tasks (update_id, kind, task_id) values (?, ?, ?)", named);
        }

        activity.recordForMeeting(context.project().getId(), context.meeting().getId(),
                existing.isEmpty() ? "posted a standup update in" : "edited their standup update in",
                Text.truncate(context.meeting().getTitle(), 60), DAY.format(date));
        live.meetingWorkflowChanged(context.project().getId(), context.meeting().getId(), "standup");
        return standup(context, date, days);
    }

    // ---------- Blockers ----------

    @Transactional
    public Standup addBlocker(String meetingId, String dateText, BlockerRequest request) {
        Context context = workflows.change(meetingId, MeetingTypes.STANDUP);
        workflows.requireParticipant(context, NOT_INVITED);
        List<LocalDate> days = recentDays(context.meeting());
        LocalDate date = requireOpenDay(dateText, days);
        BlockerRequest body = request == null ? new BlockerRequest(null, null, null, null) : request;

        String description = Text.trim(body.description());
        FieldErrors errors = new FieldErrors();
        if (description.isEmpty()) {
            errors.add("description", "Say what’s blocking you.");
        }
        checkLength(errors, "description", description, BLOCKER_MAX);
        LocalDate followUp = MeetingWorkflows.parseDate(body.followUpDate(), "followUpDate", "Use a date like 2026-12-07.");
        if (followUp != null && followUp.isBefore(date)) {
            errors.add("followUpDate", "Choose a day on or after the standup.");
        }
        errors.throwIfAny();
        Task task = workflows.optionalTask(Text.trimToNull(body.taskId()), context.project(), "taskId");
        String responsible = workflows.optionalMember(Text.trimToNull(body.responsibleId()), context.project(),
                "responsibleId");

        LocalDateTime now = MeetingWorkflows.utc(time.now());
        jdbc.update("insert into standup_blockers (id, meeting_id, occurrence_date, reported_by, description, task_id,"
                + " responsible_id, follow_up_date, created_at, updated_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                Ids.newId("sb"), context.meeting().getId(), date, workflows.me(), description,
                task == null ? null : task.getId(), responsible, followUp, now, now);

        recordBlocker(context, "reported a blocker");
        notifyResponsible(context, responsible, description, task);
        live.meetingWorkflowChanged(context.project().getId(), context.meeting().getId(), "standup");
        return standup(context, date, days);
    }

    /**
     * Changes a blocker: any of description, taskId, responsibleId, followUpDate (null clears the last
     * three), and resolved (true needs a resolution: how it was resolved; false reopens it). If-Match:
     * the blocker's version (optional).
     */
    @Transactional
    public Standup updateBlocker(String blockerId, PatchBody changes, Long expectedVersion) {
        // Locking reads only (they see the latest committed row): the blocker, then its meeting.
        List<String> meetingIds = jdbc.queryForList("select meeting_id from standup_blockers where id = ? for update",
                String.class, blockerId);
        if (meetingIds.isEmpty()) {
            throw new NotFoundException("This blocker no longer exists.");
        }
        Context context = workflows.change(meetingIds.get(0), MeetingTypes.STANDUP);
        Map<String, Object> row = findBlocker(blockerId);
        String me = workflows.me();
        boolean involved = me.equals(row.get("reported_by")) || me.equals(row.get("responsible_id"));
        if (!(involved && workflows.has(context.project(), ProjectPermission.PARTICIPATE_MEETINGS))
                && !workflows.has(context.project(), ProjectPermission.MANAGE_MEETINGS)) {
            throw new ForbiddenException("Only who reported this blocker, who’s responsible for it, or someone who may"
                    + " schedule meetings can change it.");
        }
        long version = ((Number) row.get("version")).longValue();
        LocalDate date = MeetingWorkflows.toDate(row.get("occurrence_date"));
        List<LocalDate> days = recentDays(context.meeting());
        if (expectedVersion != null && expectedVersion != version) {
            throw ConflictException.outdated("Someone changed this blocker after you opened it. Check it again before"
                    + " you save.", standup(context, date, days));
        }

        boolean wasResolved = row.get("resolved_at") != null;
        String description = Text.trim(changes.string("description", (String) row.get("description")));
        String taskId = Text.trimToNull(changes.string("taskId", (String) row.get("task_id")));
        String responsible = Text.trimToNull(changes.string("responsibleId", (String) row.get("responsible_id")));
        LocalDate currentFollowUp = MeetingWorkflows.toDate(row.get("follow_up_date"));
        LocalDate followUp = MeetingWorkflows.parseDate(changes.string("followUpDate",
                currentFollowUp == null ? null : currentFollowUp.toString()), "followUpDate",
                "Use a date like 2026-12-07.");
        boolean resolved = changes.bool("resolved", wasResolved);
        String resolution = resolved ? Text.trim(changes.string("resolution", (String) row.get("resolution"))) : "";

        FieldErrors errors = new FieldErrors();
        if (description.isEmpty()) {
            errors.add("description", "Say what’s blocking you.");
        }
        checkLength(errors, "description", description, BLOCKER_MAX);
        if (followUp != null && followUp.isBefore(date)) {
            errors.add("followUpDate", "Choose a day on or after the standup.");
        }
        if (resolved && resolution.isEmpty()) {
            errors.add("resolution", "Say how it was resolved.");
        }
        checkLength(errors, "resolution", resolution, BLOCKER_MAX);
        errors.throwIfAny();
        // Only a changed task or person is checked again (one that was fine when chosen stays so).
        Task task = Objects.equals(taskId, row.get("task_id")) || taskId == null ? null
                : workflows.optionalTask(taskId, context.project(), "taskId");
        if (!Objects.equals(responsible, row.get("responsible_id"))) {
            workflows.optionalMember(responsible, context.project(), "responsibleId");
        }

        LocalDateTime now = MeetingWorkflows.utc(time.now());
        // Resolving keeps who resolved it first, and when; reopening clears both.
        jdbc.update("update standup_blockers set description = ?, task_id = ?, responsible_id = ?, follow_up_date = ?,"
                + " resolution = ?, resolved_by = case when ? then coalesce(resolved_by, ?) else null end,"
                + " resolved_at = case when ? then coalesce(resolved_at, ?) else null end, updated_at = ?,"
                + " version = version + 1 where id = ?",
                description, taskId, responsible, followUp, resolution, resolved, me, resolved, now, now, blockerId);

        String action = resolved && !wasResolved ? "resolved a blocker" : !resolved && wasResolved
                ? "reopened a blocker" : "updated a blocker";
        recordBlocker(context, action);
        if (!Objects.equals(responsible, row.get("responsible_id"))) {
            notifyResponsible(context, responsible, description, task != null ? task : workflows.findTask(taskId));
        }
        live.meetingWorkflowChanged(context.project().getId(), context.meeting().getId(), "standup");
        return standup(context, date, days);
    }

    // ---------- Helpers ----------

    /** The blocker as it is now (a locking read; it's already locked by then). */
    private Map<String, Object> findBlocker(String blockerId) {
        List<Map<String, Object>> rows = jdbc.queryForList("select * from standup_blockers where id = ? for update",
                blockerId);
        if (rows.isEmpty()) {
            throw new NotFoundException("This blocker no longer exists.");
        }
        return rows.get(0);
    }

    /**
     * In the activity feed, about the meeting only: who reported or resolved a blocker, never what it
     * says or which task it's about (only the standup's participants see that).
     */
    private void recordBlocker(Context context, String action) {
        activity.recordForMeeting(context.project().getId(), context.meeting().getId(), action + " in",
                Text.truncate(context.meeting().getTitle(), 60), null);
    }

    /**
     * Tells the person made responsible (not yourself). About a bug, the bug's key is the target, so
     * someone who can't see Issues & Bugs isn't told what a bug's blocker says (NotificationService).
     */
    private void notifyResponsible(Context context, String responsibleId, String description, Task task) {
        boolean aboutABug = task != null && "bug".equals(task.getType());
        notifications.notify(responsibleId, "meeting_action", context.project().getId(),
                aboutABug ? "made you responsible for a blocker on" : "made you responsible for a blocker in",
                aboutABug ? task.getKey() : Text.truncate(context.meeting().getTitle(), 60),
                Text.truncate(description, 255), NotificationSubject.meeting(context.meeting().getId()));
    }

    private static void checkLength(FieldErrors errors, String field, String text, int max) {
        if (text.length() > max && !errors.has(field)) {
            errors.add(field, "Keep it under " + max + " characters.");
        }
    }

    /** A day updates and blockers can be posted for: one of the standup's last 14 days, up to today. */
    private static LocalDate requireOpenDay(String dateText, List<LocalDate> days) {
        LocalDate date = MeetingWorkflows.parseDate(dateText, "date", "Use a date like 2026-12-07.");
        if (date == null || !days.contains(date)) {
            throw ValidationException.of("date", "Updates are for one of this standup’s days (its last " + DAYS_SHOWN
                    + ", up to today).");
        }
        return date;
    }

    private static LocalDate firstDay(Meeting meeting) {
        return LocalDate.ofInstant(meeting.getStartsAt(), meeting.zone());
    }

    /**
     * The standup's days up to today (in its own time zone), the most recent first, at most 14; for a
     * cancelled one, up to the day it was cancelled.
     */
    List<LocalDate> recentDays(Meeting meeting) {
        ZoneId zone = meeting.zone();
        LocalDate last = LocalDate.ofInstant(time.now(), zone);
        if (meeting.isCancelled()) {
            LocalDate cancelled = LocalDate.ofInstant(meeting.getCancelledAt(), zone);
            last = cancelled.isBefore(last) ? cancelled : last;
        }
        Instant to = last.plusDays(1).atStartOfDay(zone).toInstant();
        Instant from = last.minusWeeks(DAYS_SHOWN + 1L).atStartOfDay(zone).toInstant();
        List<Instant> starts = MeetingOccurrences.between(meeting.getStartsAt(), zone, meeting.repeatRule(), 0, from, to);
        Set<LocalDate> days = new LinkedHashSet<>();
        for (int i = starts.size() - 1; i >= 0 && days.size() < DAYS_SHOWN; i--) {
            days.add(LocalDate.ofInstant(starts.get(i), zone));
        }
        return List.copyOf(days);
    }

    /** The day as the signed-in user may see it: a few queries for the whole day, none per person. */
    private Standup standup(Context context, LocalDate date, List<LocalDate> days) {
        Meeting meeting = context.meeting();
        boolean canSeeAll = workflows.isParticipant(context) || workflows.isOrganizer(meeting)
                || workflows.has(context.project(), ProjectPermission.MANAGE_MEETINGS);
        boolean canSubmit = !meeting.isCancelled() && days.contains(date)
                && workflows.has(context.project(), ProjectPermission.PARTICIPATE_MEETINGS)
                && workflows.isParticipant(context);
        boolean seesBugs = workflows.has(context.project(), ProjectPermission.VIEW_BUGS);

        Map<String, List<TaskRef>> completed = new HashMap<>();
        Map<String, List<TaskRef>> planned = new HashMap<>();
        Map<String, Integer> counts = new HashMap<>();
        jdbc.query("select ut.update_id, ut.kind, " + TASK_COLUMNS + " from standup_update_tasks ut"
                + " join standup_updates u on u.id = ut.update_id join tasks t on t.id = ut.task_id"
                + " left join bug_details b on b.task_id = t.id"
                + " where u.meeting_id = ? and u.occurrence_date = ? order by t.task_number", row -> {
                    TaskRef task = taskRef(row);
                    boolean done = "completed".equals(row.getString("kind"));
                    // Counted for everyone alike; listed only when the viewer can see it (a bug needs Issues & Bugs).
                    counts.merge(done ? "completed" : "today", 1, Integer::sum);
                    if (seesBugs || !"bug".equals(task.type())) {
                        (done ? completed : planned).computeIfAbsent(row.getString("update_id"),
                                id -> new ArrayList<>()).add(task);
                    }
                }, meeting.getId(), date);

        List<Update> updates = jdbc.query("select * from standup_updates where meeting_id = ? and occurrence_date = ?"
                + " order by submitted_at, id", (row, n) -> new Update(row.getString("id"), row.getString("user_id"),
                        date, row.getString("yesterday"), row.getString("today"), row.getString("notes"),
                        row.getBoolean("needs_help"), completed.getOrDefault(row.getString("id"), List.of()),
                        planned.getOrDefault(row.getString("id"), List.of()),
                        MeetingWorkflows.instant(row.getObject("submitted_at", LocalDateTime.class)),
                        MeetingWorkflows.instant(row.getObject("updated_at", LocalDateTime.class)),
                        row.getLong("version")), meeting.getId(), date);

        Set<String> participants = new LinkedHashSet<>(workflows.participantIds(context));
        updates.forEach(update -> participants.add(update.userId()));
        Set<String> submitted = new LinkedHashSet<>();
        updates.forEach(update -> submitted.add(update.userId()));
        List<String> pendingIds = participants.stream().filter(id -> !submitted.contains(id)).toList();
        List<String> needHelpIds = updates.stream().filter(Update::needsHelp).map(Update::userId).toList();
        int activeBlockers = jdbc.queryForObject("select count(*) from standup_blockers where meeting_id = ?"
                + " and resolved_at is null", Integer.class, meeting.getId());
        Summary summary = new Summary(participants.size(), submitted.size(), pendingIds.size(),
                counts.getOrDefault("completed", 0), counts.getOrDefault("today", 0), activeBlockers,
                needHelpIds.size(), canSeeAll ? pendingIds : List.of(), canSeeAll ? needHelpIds : List.of());

        // Everyone else sees the blockers they reported or are responsible for (they may change those).
        String me = workflows.me();
        List<Blocker> blockers = blockers(meeting, date, seesBugs).stream()
                .filter(blocker -> canSeeAll || me.equals(blocker.reportedBy()) || me.equals(blocker.responsibleId()))
                .toList();
        return new Standup(meeting.getId(), date, days, canSeeAll, canSubmit, List.copyOf(participants), summary,
                canSeeAll ? updates : List.of(), blockers);
    }

    /** The blockers not yet resolved, and those reported on this day; open ones first. */
    private List<Blocker> blockers(Meeting meeting, LocalDate date, boolean seesBugs) {
        return jdbc.query("select bl.*, " + TASK_COLUMNS + " from standup_blockers bl"
                + " left join tasks t on t.id = bl.task_id left join bug_details b on b.task_id = t.id"
                + " where bl.meeting_id = ? and (bl.resolved_at is null or bl.occurrence_date = ?)"
                + " order by bl.resolved_at is not null, bl.created_at, bl.id", (row, n) -> {
                    TaskRef task = row.getString("ref_id") == null ? null : taskRef(row);
                    boolean hidden = task != null && !seesBugs && "bug".equals(task.type());
                    Object followUp = row.getObject("follow_up_date");
                    return new Blocker(row.getString("id"), row.getObject("occurrence_date", LocalDate.class),
                            row.getString("reported_by"), row.getString("description"), hidden ? null : task, hidden,
                            row.getString("responsible_id"),
                            followUp == null ? null : row.getObject("follow_up_date", LocalDate.class),
                            row.getString("resolution"), row.getString("resolved_by"),
                            MeetingWorkflows.instant(row.getObject("resolved_at", LocalDateTime.class)),
                            MeetingWorkflows.instant(row.getObject("created_at", LocalDateTime.class)),
                            row.getLong("version"));
                }, meeting.getId(), date);
    }

    private static TaskRef taskRef(ResultSet row) throws SQLException {
        return new TaskRef(row.getString("ref_id"), row.getString("task_key"), row.getString("task_title"),
                row.getString("task_type"), row.getString("task_status"), row.getString("bug_status"),
                row.getString("task_assignee"));
    }
}
