package com.devflow.meeting;

import com.devflow.auth.ProjectPermission;
import com.devflow.common.TimeSource;
import com.devflow.common.ValidationException;
import com.devflow.meeting.MeetingHistoryResponses.HistoryEntry;
import com.devflow.meeting.MeetingHistoryResponses.HistoryPage;
import com.devflow.meeting.MeetingHistoryResponses.MinutesState;
import com.devflow.meeting.MeetingHistoryResponses.PastMeeting;
import com.devflow.meeting.MeetingHistoryResponses.PastPage;
import com.devflow.meeting.MeetingWorkflows.Context;
import com.devflow.project.Project;
import com.devflow.project.ProjectService;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Meeting history: what happened to one meeting, and the meetings a project already had.
 *
 *   history   the meeting's entries in the project's activity feed (activity.meeting_id), newest first,
 *             a page at a time, with when it was scheduled and cancelled even when the feed has no entry
 *             for that (meetings scheduled before entries named their meeting). Entries about a bug are
 *             left out for people who don't see Issues & Bugs, as in the feed.
 *   past      the project's occurrences that are over, newest first, 30 days at a time, cancelled ones
 *             too: each with its minutes (published ones; drafts only for people who may write them),
 *             the decisions logged from them and their action items still open.
 *
 * Both need the meeting's project and Meetings in it (meetings.view), checked here on the server.
 */
@Service
public class MeetingHistoryService {

    static final int DEFAULT_LIMIT = 30;
    static final int MAX_LIMIT = 100;
    static final Duration PAST_WINDOW = Duration.ofDays(30);
    /** The most occurrences one page of past meetings lists (the newest). */
    static final int MAX_PAST = 300;
    /** A page with nothing in it looks further back, up to this many windows (about a year). */
    static final int MAX_EMPTY_WINDOWS = 12;

    /** "<epoch millis>_<activity id>": where the previous page ended. */
    private static final Pattern CURSOR = Pattern.compile("(\\d{1,15})_([A-Za-z0-9-]{1,64})");
    private static final String SCHEDULED = "scheduled meeting";
    private static final String CANCELLED = "cancelled meeting";

    private final MeetingWorkflows workflows;
    private final MeetingMinutesService minutes;
    private final MeetingRepository meetings;
    private final ProjectService projects;
    private final JdbcTemplate jdbc;
    private final TimeSource time;

    public MeetingHistoryService(MeetingWorkflows workflows, MeetingMinutesService minutes,
            MeetingRepository meetings, ProjectService projects, JdbcTemplate jdbc, TimeSource time) {
        this.workflows = workflows;
        this.minutes = minutes;
        this.meetings = meetings;
        this.projects = projects;
        this.jdbc = jdbc;
        this.time = time;
    }

    // ---------- One meeting's history ----------

    @Transactional(readOnly = true)
    public HistoryPage history(String meetingId, String cursorText, int limit) {
        Context context = workflows.read(meetingId, null);
        Meeting meeting = context.meeting();
        int size = Math.clamp(limit, 1, MAX_LIMIT);
        Cursor cursor = parseCursor(cursorText);
        boolean seesBugs = workflows.has(context.project(), ProjectPermission.VIEW_BUGS);

        List<Object> args = new ArrayList<>(List.of(meeting.getId(), seesBugs));
        String before = "";
        if (cursor != null) {
            LocalDateTime at = utc(cursor.at());
            before = " and (a.created_at < ? or (a.created_at = ? and a.id < ?))";
            args.addAll(List.of(at, at, cursor.id()));
        }
        args.add(size + 1);
        List<HistoryEntry> rows = jdbc.query("select a.id, a.actor_id, a.action, a.target, a.detail, a.created_at"
                + " from activity a where a.meeting_id = ? and (? or not exists (select 1 from tasks t"
                + " where t.project_id = a.project_id and t.task_key = a.target and t.type = 'bug'))" + before
                + " order by a.created_at desc, a.id desc limit ?",
                (rs, n) -> new HistoryEntry(rs.getString("id"), rs.getString("actor_id"), rs.getString("action"),
                        rs.getString("target"), rs.getString("detail"),
                        rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)),
                args.toArray());

        // Scheduling and cancelling are on the meeting itself: shown from there when no entry says so.
        List<HistoryEntry> merged = new ArrayList<>(rows);
        if (!hasEntry(meeting.getId(), SCHEDULED)) {
            merged.add(new HistoryEntry("scheduled-" + meeting.getId(), meeting.getCreatedBy(), SCHEDULED,
                    meeting.getTitle(), null, meeting.getCreatedAt()));
        }
        if (meeting.isCancelled() && !hasEntry(meeting.getId(), CANCELLED)) {
            merged.add(new HistoryEntry("cancelled-" + meeting.getId(), meeting.getCancelledBy(), CANCELLED,
                    meeting.getTitle(), null, meeting.getCancelledAt()));
        }
        List<HistoryEntry> page = merged.stream()
                .filter(entry -> cursor == null || cursor.isAfter(entry))
                .sorted(Comparator.comparing(HistoryEntry::createdAt).thenComparing(HistoryEntry::id).reversed())
                .toList();
        boolean more = page.size() > size;
        page = page.subList(0, Math.min(size, page.size()));
        String next = more ? page.get(page.size() - 1).createdAt().toEpochMilli() + "_" + page.get(page.size() - 1).id()
                : null;
        return new HistoryPage(meeting.getId(), page, next);
    }

    private boolean hasEntry(String meetingId, String action) {
        Integer count = jdbc.queryForObject("select count(*) from activity where meeting_id = ? and action = ?",
                Integer.class, meetingId, action);
        return count != null && count > 0;
    }

    private record Cursor(Instant at, String id) {

        /** The entry comes after this cursor in the newest-first order (on a later page). */
        boolean isAfter(HistoryEntry entry) {
            int byTime = entry.createdAt().compareTo(at);
            return byTime < 0 || (byTime == 0 && entry.id().compareTo(id) < 0);
        }
    }

    private static Cursor parseCursor(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Matcher matcher = CURSOR.matcher(text.trim());
        if (!matcher.matches()) {
            throw ValidationException.of("before", "Use the nextCursor of the previous page.");
        }
        return new Cursor(Instant.ofEpochMilli(Long.parseLong(matcher.group(1))), matcher.group(2));
    }

    // ---------- The project's past meetings ----------

    @Transactional(readOnly = true)
    public PastPage past(String projectId, String beforeText) {
        Project project = projects.requireVisible(projectId, ProjectPermission.VIEW_MEETINGS);
        Instant now = time.now();
        Instant to = now;
        if (beforeText != null && !beforeText.isBlank()) {
            Instant before = MeetingValidator.parseInstant(beforeText);
            if (before == null) {
                throw ValidationException.of("before", "Use a date and time like 2026-12-07T00:00:00Z.");
            }
            to = before.isBefore(now) ? before : now;
        }
        List<Meeting> started = meetings.findStartedBefore(project.getId(), to);
        for (int window = 1; ; window++) {
            Instant from = to.minus(PAST_WINDOW);
            List<PastMeeting> items = occurrences(started, from, to);
            boolean earlier = started.stream().anyMatch(meeting -> meeting.getStartsAt().isBefore(from));
            if (!items.isEmpty() || !earlier || window == MAX_EMPTY_WINDOWS) {
                return new PastPage(project.getId(), withDetails(project, items, from, to), earlier ? from : null);
            }
            to = from;
        }
    }

    /** The occurrences that started in [from, to) and were over by then, newest first (at most MAX_PAST). */
    private static List<PastMeeting> occurrences(List<Meeting> started, Instant from, Instant to) {
        List<PastMeeting> items = new ArrayList<>();
        for (Meeting meeting : started) {
            Duration length = Duration.ofMinutes(meeting.getDurationMinutes());
            if (meeting.isCancelled() && meeting.repeatRule() == MeetingOccurrences.Repeat.NONE) {
                // A one-off meeting: it took place if it was cancelled after it started, else it says so.
                Instant start = meeting.getStartsAt();
                if (!start.isBefore(from) && start.isBefore(to) && !start.plus(length).isAfter(to)) {
                    items.add(past(meeting, start, !meeting.getCancelledAt().isAfter(start)));
                }
                continue;
            }
            // A repeating one stops at its cancellation (the occurrences after it never took place).
            Instant end = meeting.isCancelled() && meeting.getCancelledAt().isBefore(to) ? meeting.getCancelledAt() : to;
            if (!end.isAfter(from)) {
                continue;
            }
            for (Instant start : MeetingOccurrences.between(meeting.getStartsAt(), meeting.zone(),
                    meeting.repeatRule(), 0, from, end)) {
                if (!start.plus(length).isAfter(to)) {
                    items.add(past(meeting, start, false));
                }
            }
        }
        items.sort(Comparator.comparing(PastMeeting::startsAt).reversed().thenComparing(PastMeeting::title));
        return items.size() > MAX_PAST ? new ArrayList<>(items.subList(0, MAX_PAST)) : items;
    }

    private static PastMeeting past(Meeting meeting, Instant start, boolean cancelled) {
        return new PastMeeting(meeting.getId(), meeting.getTitle(), meeting.getMeetingType(), start,
                meeting.getDurationMinutes(), meeting.getTimeZone(), LocalDate.ofInstant(start, meeting.zone()),
                cancelled, null, 0, 0, 0);
    }

    /** Each occurrence's minutes, decisions and action items, read for the whole window at once. */
    private List<PastMeeting> withDetails(Project project, List<PastMeeting> items, Instant from, Instant to) {
        if (items.isEmpty()) {
            return items;
        }
        // Dates in each meeting's own time zone: a day either side covers them all.
        LocalDate first = LocalDate.ofInstant(from, ZoneOffset.UTC).minusDays(1);
        LocalDate last = LocalDate.ofInstant(to, ZoneOffset.UTC).plusDays(1);
        Map<String, MinutesRow> minutesByKey = new HashMap<>();
        jdbc.query("select mm.meeting_id, mm.occurrence_date, mm.status, mm.revision,"
                + " (select count(*) from meeting_minutes_action_items i where i.minutes_id = mm.id) as items,"
                + " (select count(*) from meeting_minutes_action_items i left join tasks t on t.id = i.task_id"
                + " where i.minutes_id = mm.id and case when t.id is not null then t.status <> 'done'"
                + " else i.status in ('open', 'in_progress') end) as open_items"
                + " from meeting_minutes mm join meetings m on m.id = mm.meeting_id"
                + " where m.project_id = ? and mm.occurrence_date between ? and ?", rs -> {
                    minutesByKey.put(key(rs.getString("meeting_id"), rs.getObject("occurrence_date", LocalDate.class)),
                            new MinutesRow(rs.getString("status"), rs.getInt("revision"), rs.getInt("items"),
                                    rs.getInt("open_items")));
                }, project.getId(), first, last);
        Map<String, Integer> decisionsByKey = new HashMap<>();
        jdbc.query("select meeting_id, occurrence_date, count(*) as decisions from project_decisions"
                + " where project_id = ? and source = 'minutes' and status <> 'withdrawn'"
                + " and occurrence_date between ? and ? group by meeting_id, occurrence_date", rs -> {
                    decisionsByKey.put(key(rs.getString("meeting_id"), rs.getObject("occurrence_date", LocalDate.class)),
                            rs.getInt("decisions"));
                }, project.getId(), first, last);

        Map<String, Boolean> writes = new HashMap<>();
        List<PastMeeting> result = new ArrayList<>();
        for (PastMeeting item : items) {
            String key = key(item.meetingId(), item.date());
            MinutesRow row = minutesByKey.get(key);
            MinutesState state = null;
            int itemCount = 0;
            int open = 0;
            if (row != null && row.revision() > 0) {
                state = new MinutesState("archived".equals(row.status()) ? "archived" : "published", row.revision());
                itemCount = row.items();
                open = row.openItems();
            } else if (row != null && writes.computeIfAbsent(item.meetingId(), id -> canWrite(id, project))) {
                state = new MinutesState("draft", 0);
            }
            result.add(new PastMeeting(item.meetingId(), item.title(), item.meetingType(), item.startsAt(),
                    item.durationMinutes(), item.timeZone(), item.date(), item.cancelled(), state,
                    state == null || "draft".equals(state.status()) ? 0 : decisionsByKey.getOrDefault(key, 0),
                    open, itemCount));
        }
        return result;
    }

    /** Whether the signed-in user may write this meeting's minutes (and so sees its drafts). */
    private boolean canWrite(String meetingId, Project project) {
        Meeting meeting = meetings.findById(meetingId).orElse(null);
        return meeting != null && minutes.canWrite(new Context(meeting, project));
    }

    private record MinutesRow(String status, int revision, int items, int openItems) {
    }

    private static String key(String meetingId, LocalDate date) {
        return meetingId + "|" + date;
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
