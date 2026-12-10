package com.devflow.meeting;

import com.devflow.activity.ActivityService;
import com.devflow.auth.AccessPolicy;
import com.devflow.auth.ProjectPermission;
import com.devflow.common.ConflictException;
import com.devflow.common.CurrentUser;
import com.devflow.common.NotFoundException;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.common.ValidationException;
import com.devflow.live.LiveUpdates;
import com.devflow.notification.NotificationService;
import com.devflow.notification.NotificationSubject;
import com.devflow.project.Project;
import com.devflow.project.ProjectService;
import com.devflow.task.Task;
import com.devflow.task.TaskMeta;
import com.devflow.task.TaskRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Meeting-to-task linking (meeting_work_items): the tasks, stories and bugs a meeting is about.
 *
 *   GET    /api/meetings/{meetingId}/work-items           meetings.view: the linked items you can see
 *   POST   /api/meetings/{meetingId}/work-items           meetings.manage: link { taskIds } (skips ones already linked)
 *   DELETE /api/meetings/{meetingId}/work-items/{taskId}  meetings.manage: unlink (the task itself is untouched)
 *   GET    /api/tasks/{taskId}/meetings                   the meetings a task or bug you can see is linked to
 *
 * Only work from the meeting's own project can be linked, and only what the user can see (a bug also
 * needs bugs.view; it 404s otherwise, as if it didn't exist). Lists leave out bugs for people without
 * bugs.view, so a meeting never shows work its viewer couldn't open. Linking and unlinking are in the
 * activity feed and go out live ("meeting.work_items", with the meeting's id only: each page reloads
 * the list with its own access); a newly linked item's assignee is notified ("meeting_work", under
 * Settings > Notifications, "Meetings and calls"). Unlinking never changes the task.
 */
@Service
public class MeetingWorkItemsService {

    static final int MAX_PER_REQUEST = 50;
    static final int MAX_PER_MEETING = 100;

    private static final String ITEMS_SQL = """
            select t.id, t.project_id, t.task_key, t.title, t.type, t.status, t.priority, t.assignee_id, t.due_date,
                   b.status as bug_status, b.severity, l.linked_by, l.linked_at
            from meeting_work_items l
            join tasks t on t.id = l.task_id
            left join bug_details b on b.task_id = t.id
            where l.meeting_id = ?
            order by l.linked_at, t.task_number""";

    private final MeetingRepository meetings;
    private final TaskRepository tasks;
    private final ProjectService projects;
    private final AccessPolicy access;
    private final ActivityService activity;
    private final NotificationService notifications;
    private final LiveUpdates live;
    private final CurrentUser currentUser;
    private final TimeSource time;
    private final JdbcTemplate jdbc;

    public MeetingWorkItemsService(MeetingRepository meetings, TaskRepository tasks,
            ProjectService projects, AccessPolicy access, ActivityService activity, NotificationService notifications,
            LiveUpdates live, CurrentUser currentUser, TimeSource time, JdbcTemplate jdbc) {
        this.meetings = meetings;
        this.tasks = tasks;
        this.projects = projects;
        this.access = access;
        this.activity = activity;
        this.notifications = notifications;
        this.live = live;
        this.currentUser = currentUser;
        this.time = time;
        this.jdbc = jdbc;
    }

    /** The meeting's linked items the signed-in user can see, in the order they were linked. */
    @Transactional(readOnly = true)
    public List<WorkItemResponse> list(String meetingId) {
        Meeting meeting = requireMeeting(meetingId);
        Project project = projects.requireVisible(meeting.getProjectId(), ProjectPermission.VIEW_MEETINGS);
        return items(meeting, project);
    }

    /** Links these tasks, stories or bugs (from the meeting's project); those already linked are skipped. */
    @Transactional
    public List<WorkItemResponse> link(String meetingId, WorkItemsRequest request) {
        lockMeeting(meetingId);
        Meeting meeting = requireMeeting(meetingId);
        Project project = requireManage(meeting);
        List<String> ids = distinct(request == null ? null : request.taskIds());
        if (ids.isEmpty()) {
            throw ValidationException.of("taskIds", "Choose at least one task or bug.");
        }
        if (ids.size() > MAX_PER_REQUEST) {
            throw ValidationException.of("taskIds", "Link at most " + MAX_PER_REQUEST + " at a time.");
        }
        Map<String, Task> found = tasks.findAllById(ids).stream()
                .collect(Collectors.toMap(Task::getId, Function.identity()));
        List<Task> chosen = new ArrayList<>();
        for (String id : ids) {
            chosen.add(requireLinkable(found.get(id), project));
        }

        Set<String> linked = new HashSet<>(linkedTaskIds(meeting.getId()));
        List<Task> added = chosen.stream().filter(task -> !linked.contains(task.getId())).toList();
        if (linked.size() + added.size() > MAX_PER_MEETING) {
            throw ValidationException.of("taskIds", "A meeting can have up to " + MAX_PER_MEETING + " linked items.");
        }
        LocalDateTime now = LocalDateTime.ofInstant(time.now(), ZoneOffset.UTC);
        // The meeting is locked (lockMeeting), so nobody else links to it meanwhile: plain inserts.
        for (Task task : added) {
            jdbc.update("insert into meeting_work_items (meeting_id, task_id, linked_by, linked_at) values (?, ?, ?, ?)",
                    meeting.getId(), task.getId(), currentUser.id(), now);
        }
        List<Task> inserted = added;

        if (!inserted.isEmpty()) {
            for (Task task : inserted) {
                // One entry per item, its key as the target: the feed leaves a bug's entry out for
                // people without Issues & Bugs (ActivityService.latest), as it does for the bug itself.
                activity.recordForMeeting(project.getId(), meeting.getId(), "linked to meeting", task.getKey(),
                        Text.truncate(meeting.getTitle(), 255));
            }
            for (Task task : inserted) {
                // Only the assignee, about their own item; the target is the key, so a bug's assignee
                // without Issues & Bugs isn't told (NotificationService checks it).
                notifications.notify(task.getAssigneeId(), "meeting_work", project.getId(), "linked", task.getKey(),
                        Text.truncate(meeting.getTitle(), 255), NotificationSubject.meeting(meeting.getId()));
            }
            live.meetingWorkItemsChanged(project.getId(), meeting.getId());
        }
        return items(meeting, project);
    }

    /** Removes the link only: the task, its status, assignee, comments and history stay as they are. */
    @Transactional
    public void unlink(String meetingId, String taskId) {
        lockMeeting(meetingId);
        Meeting meeting = requireMeeting(meetingId);
        Project project = requireManage(meeting);
        Task task = tasks.findById(taskId).orElse(null);
        if (task == null || !task.getProjectId().equals(project.getId()) || !seesItem(task, project)) {
            throw new NotFoundException("This item isn’t linked to the meeting.");
        }
        int removed = jdbc.update("delete from meeting_work_items where meeting_id = ? and task_id = ?",
                meeting.getId(), task.getId());
        if (removed == 0) {
            throw new NotFoundException("This item isn’t linked to the meeting.");
        }
        activity.recordForMeeting(project.getId(), meeting.getId(), "unlinked from meeting", task.getKey(),
                Text.truncate(meeting.getTitle(), 255));
        live.meetingWorkItemsChanged(project.getId(), meeting.getId());
    }

    /**
     * The meetings a task, story or bug is linked to, each with its next start as its only occurrence
     * (however far ahead; none when it's over or cancelled): 404 when the signed-in user can't see the
     * item; none without Meetings in its project. Upcoming ones first (soonest first), then past and
     * cancelled ones (most recent first).
     */
    @Transactional(readOnly = true)
    public List<MeetingResponse> meetingsFor(String taskId) {
        Task task = tasks.findById(taskId).orElseThrow(() -> new NotFoundException("This task no longer exists."));
        Project project = projects.require(task.getProjectId());
        if (!access.canView(project) || !seesItem(task, project)) {
            throw new NotFoundException("This task no longer exists.");
        }
        if (!access.has(project, ProjectPermission.VIEW_MEETINGS)) {
            return List.of();
        }
        List<String> meetingIds = jdbc.queryForList("select meeting_id from meeting_work_items where task_id = ?",
                String.class, task.getId());
        Instant now = time.now();
        return meetings.findAllById(meetingIds).stream()
                .filter(meeting -> meeting.getProjectId().equals(project.getId()))
                .map(meeting -> MeetingResponse.from(meeting, project.getMeetingUrl(), nextStart(meeting, now)))
                .sorted(Comparator.comparing((MeetingResponse meeting) -> meeting.occurrences().isEmpty())
                        .thenComparing(MeetingWorkItemsService::sortTime)
                        .thenComparing(MeetingResponse::title))
                .toList();
    }

    // ---------- Helpers ----------

    /** The start that's on now or comes next, as a list of one (none when it's over or cancelled). */
    private static List<Instant> nextStart(Meeting meeting, Instant now) {
        if (meeting.isCancelled()) {
            return List.of();
        }
        return MeetingOccurrences.next(meeting.getStartsAt(), meeting.zone(), meeting.repeatRule(),
                now.minus(Duration.ofMinutes(meeting.getDurationMinutes()))).map(List::of).orElse(List.of());
    }

    /** Upcoming: the next start (soonest first); others: the first start, newest first. */
    private static long sortTime(MeetingResponse meeting) {
        return meeting.occurrences().isEmpty() ? -meeting.startsAt().toEpochMilli()
                : meeting.occurrences().get(0).toEpochMilli();
    }

    /**
     * Locks the meeting's row first thing in a change, so two changes to its links (or a change and
     * cancelling it) run one after the other: the 100-per-meeting check and the cancelled check see
     * the other's result, and inserts can't deadlock. Reads after it see what was committed before.
     */
    private void lockMeeting(String meetingId) {
        jdbc.queryForList("select id from meetings where id = ? for update", String.class, meetingId);
    }

    private Meeting requireMeeting(String meetingId) {
        return meetings.findById(meetingId).orElseThrow(() -> new NotFoundException("This meeting no longer exists."));
    }

    /** Linking and unlinking: the meeting's project, Meetings in it, meetings.manage, and not cancelled. */
    private Project requireManage(Meeting meeting) {
        Project project = projects.require(meeting.getProjectId());
        access.requireModule(project, ProjectPermission.VIEW_MEETINGS);
        access.require(project, ProjectPermission.MANAGE_MEETINGS, MeetingService.MANAGE_MESSAGE);
        if (meeting.isCancelled()) {
            throw new ConflictException("“" + meeting.getTitle() + "” was cancelled, so it can’t be changed.");
        }
        return project;
    }

    /**
     * A task this user may link to the meeting: it exists and they can see it (404 otherwise, the same
     * as for one that doesn't exist), and it's from the meeting's project (400).
     */
    private Task requireLinkable(Task task, Project meetingProject) {
        if (task == null) {
            throw new NotFoundException("One of these tasks or bugs doesn’t exist, or you can’t see it.");
        }
        if (!task.getProjectId().equals(meetingProject.getId())) {
            Project other = projects.require(task.getProjectId());
            if (!access.canView(other) || !seesItem(task, other)) {
                throw new NotFoundException("One of these tasks or bugs doesn’t exist, or you can’t see it.");
            }
            throw ValidationException.of("taskIds", "Link work from " + meetingProject.getName() + " only.");
        }
        if (!seesItem(task, meetingProject)) {
            throw new NotFoundException("One of these tasks or bugs doesn’t exist, or you can’t see it.");
        }
        return task;
    }

    /** Tasks and stories are seen with the project; a bug also needs Issues & Bugs. */
    private boolean seesItem(Task task, Project project) {
        return !TaskMeta.BUG.equals(task.getType()) || access.has(project, ProjectPermission.VIEW_BUGS);
    }

    private List<String> linkedTaskIds(String meetingId) {
        return jdbc.queryForList("select task_id from meeting_work_items where meeting_id = ?", String.class,
                meetingId);
    }

    /** One query for the whole list (with the bugs' details): no query per item. */
    private List<WorkItemResponse> items(Meeting meeting, Project project) {
        boolean seesBugs = access.has(project, ProjectPermission.VIEW_BUGS);
        return jdbc.query(ITEMS_SQL, (row, n) -> new WorkItemResponse(row.getString("id"), row.getString("project_id"),
                        row.getString("task_key"), row.getString("title"), row.getString("type"),
                        row.getString("status"), row.getString("bug_status"), row.getString("priority"),
                        row.getString("severity"), row.getString("assignee_id"),
                        row.getObject("due_date", LocalDate.class), row.getString("linked_by"),
                        row.getObject("linked_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)),
                        meeting.getId()).stream()
                .filter(item -> seesBugs || !TaskMeta.BUG.equals(item.type()))
                .toList();
    }

    private static List<String> distinct(List<String> ids) {
        if (ids == null) {
            return List.of();
        }
        Set<String> unique = new LinkedHashSet<>();
        ids.stream().filter(Objects::nonNull).map(Text::trimToNull).filter(Objects::nonNull).forEach(unique::add);
        return List.copyOf(unique);
    }
}
