package com.devflow.meeting;

import com.devflow.auth.AccessPolicy;
import com.devflow.auth.ProjectPermission;
import com.devflow.common.ConflictException;
import com.devflow.common.CurrentUser;
import com.devflow.common.NotFoundException;
import com.devflow.common.ValidationException;
import com.devflow.project.Project;
import com.devflow.project.ProjectService;
import com.devflow.task.Task;
import com.devflow.task.TaskMeta;
import com.devflow.task.TaskRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * What the Daily Standup, Bug Review and Sprint Review sections share: finding the meeting and its
 * type, who may see and change what, the meeting row lock, and the tasks people name. Every check is
 * made here, on the server; the frontend only hides what these refuse.
 *
 *   seeing a section      the meeting's project and Meetings in it (meetings.view)
 *   organizer             who scheduled the meeting
 *   participant           someone it invites (everyone on the project, or the people chosen)
 */
@Component
class MeetingWorkflows {

    static final String PARTICIPATE_MESSAGE = "Your roles in this project don’t let you take part in meetings.";

    private final MeetingRepository meetings;
    private final ProjectService projects;
    private final AccessPolicy access;
    private final TaskRepository tasks;
    private final CurrentUser currentUser;
    private final JdbcTemplate jdbc;

    MeetingWorkflows(MeetingRepository meetings, ProjectService projects, AccessPolicy access, TaskRepository tasks,
            CurrentUser currentUser, JdbcTemplate jdbc) {
        this.meetings = meetings;
        this.projects = projects;
        this.access = access;
        this.tasks = tasks;
        this.currentUser = currentUser;
        this.jdbc = jdbc;
    }

    /** A meeting and its project, as the signed-in user may see them. */
    record Context(Meeting meeting, Project project) {
    }

    /**
     * The meeting of this type (any kind when type is null: attachments), for reading: 404 when it
     * doesn't exist or isn't of this type, 403 when the user doesn't see its project's Meetings.
     */
    Context read(String meetingId, String type) {
        Meeting meeting = meetings.findById(meetingId)
                .orElseThrow(() -> new NotFoundException("This meeting no longer exists."));
        Project project = projects.requireVisible(meeting.getProjectId(), ProjectPermission.VIEW_MEETINGS);
        requireType(meeting, type);
        return new Context(meeting, project);
    }

    /**
     * The meeting of this type (any kind when type is null), for a change: its row is locked first (so changes to its section run
     * one after the other, and cancelling it waits for them), and it mustn't be cancelled. Its kind and
     * cancellation are taken from the locked row itself: a locking read sees the latest committed row,
     * where a plain read may see the transaction's earlier snapshot (REPEATABLE READ). Every check of
     * what a change depends on (a decision's state, a blocker's version...) uses locking reads too.
     */
    Context change(String meetingId, String type) {
        List<Map<String, Object>> locked = jdbc.queryForList(
                "select meeting_type, cancelled_at from meetings where id = ? for update", meetingId);
        Context context = read(meetingId, type);
        if (locked.isEmpty()) {
            throw new NotFoundException("This meeting no longer exists.");
        }
        if (type != null && !type.equals(locked.get(0).get("meeting_type"))) {
            throw new NotFoundException("“" + context.meeting().getTitle() + "” isn’t a " + MeetingTypes.LABELS.get(type)
                    + ".");
        }
        if (locked.get(0).get("cancelled_at") != null) {
            throw new ConflictException("“" + context.meeting().getTitle() + "” was cancelled, so it can’t be changed.");
        }
        return context;
    }

    private static void requireType(Meeting meeting, String type) {
        if (type != null && !meeting.isOfType(type)) {
            throw new NotFoundException("“" + meeting.getTitle() + "” isn’t a " + MeetingTypes.LABELS.get(type) + ".");
        }
    }

    String me() {
        return currentUser.id();
    }

    boolean isOrganizer(Meeting meeting) {
        return meeting.getCreatedBy().equals(currentUser.id());
    }

    boolean isParticipant(Context context) {
        return context.meeting().invites(currentUser.id(), context.project().getMemberIds());
    }

    List<String> participantIds(Context context) {
        return context.meeting().invitedIds(context.project().getMemberIds());
    }

    boolean has(Project project, ProjectPermission permission) {
        return access.has(project, permission);
    }

    void require(Project project, ProjectPermission permission, String message) {
        access.require(project, permission, message);
    }

    void requireModule(Project project, ProjectPermission view) {
        access.requireModule(project, view);
    }

    /** Taking part (your own update, proposing decisions): meetings.participate, and invited to it. */
    void requireParticipant(Context context, String notInvitedMessage) {
        access.require(context.project(), ProjectPermission.PARTICIPATE_MEETINGS, PARTICIPATE_MESSAGE);
        if (!isParticipant(context)) {
            throw new com.devflow.common.ForbiddenException(notInvitedMessage);
        }
    }

    /**
     * Organizing: meetings.manage, or meetings.participate and the meeting's organizer (publishing and
     * archiving minutes, their documents).
     */
    boolean organizesOrManages(Context context) {
        if (access.has(context.project(), ProjectPermission.MANAGE_MEETINGS)) {
            return true;
        }
        return access.has(context.project(), ProjectPermission.PARTICIPATE_MEETINGS) && isOrganizer(context.meeting());
    }

    /** Tasks and stories are seen with the project; a bug also needs Issues & Bugs. */
    boolean seesItem(String type, Project project) {
        return !TaskMeta.BUG.equals(type) || access.has(project, ProjectPermission.VIEW_BUGS);
    }

    /**
     * The tasks named in a request, in order, without repeats: each exists, is from the meeting's
     * project and is one the user can see (404 otherwise, as for one that doesn't exist; 400 for
     * another project's work they can see).
     */
    List<Task> requireTasks(List<String> ids, Project project, String field, int max) {
        List<String> distinct = distinct(ids);
        if (distinct.size() > max) {
            throw ValidationException.of(field, "Choose at most " + max + ".");
        }
        Map<String, Task> found = tasks.findAllById(distinct).stream()
                .collect(Collectors.toMap(Task::getId, Function.identity()));
        List<Task> result = new ArrayList<>();
        for (String id : distinct) {
            result.add(requireTask(found.get(id), project, field));
        }
        return result;
    }

    /** One task named in a request (null when none is named). */
    Task optionalTask(String id, Project project, String field) {
        if (id == null) {
            return null;
        }
        return requireTask(tasks.findById(id).orElse(null), project, field);
    }

    private Task requireTask(Task task, Project project, String field) {
        if (task == null) {
            throw new NotFoundException("One of these tasks or bugs doesn’t exist, or you can’t see it.");
        }
        if (!task.getProjectId().equals(project.getId())) {
            Project other = projects.require(task.getProjectId());
            if (!access.canView(other) || !seesItem(task.getType(), other)) {
                throw new NotFoundException("One of these tasks or bugs doesn’t exist, or you can’t see it.");
            }
            throw ValidationException.of(field, "Choose work from " + project.getName() + " only.");
        }
        if (!seesItem(task.getType(), project)) {
            throw new NotFoundException("One of these tasks or bugs doesn’t exist, or you can’t see it.");
        }
        return task;
    }

    /** A task by id, without any check (null when none or gone): for naming it in the activity feed. */
    Task findTask(String id) {
        return id == null ? null : tasks.findById(id).orElse(null);
    }

    /** A DATE column as read by queryForList (java.sql.Date or LocalDate), or null. */
    static LocalDate toDate(Object value) {
        if (value == null) {
            return null;
        }
        return value instanceof java.sql.Date date ? date.toLocalDate() : (LocalDate) value;
    }

    /** Someone on the project (null when nobody is named): 400 otherwise. */
    String optionalMember(String userId, Project project, String field) {
        if (userId == null) {
            return null;
        }
        if (!project.getMemberIds().contains(userId)) {
            throw ValidationException.of(field, "Choose someone on this project.");
        }
        return userId;
    }

    static List<String> distinct(List<String> ids) {
        if (ids == null) {
            return List.of();
        }
        Set<String> unique = new LinkedHashSet<>();
        ids.stream().filter(Objects::nonNull).map(String::trim).filter(id -> !id.isEmpty()).forEach(unique::add);
        return List.copyOf(unique);
    }

    /** A date like 2026-12-07 (null when missing); 400 on anything else. */
    static LocalDate parseDate(String text, String field, String message) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(text.trim());
        } catch (DateTimeParseException ex) {
            throw ValidationException.of(field, message);
        }
    }

    static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    static Instant instant(LocalDateTime utc) {
        return utc == null ? null : utc.toInstant(ZoneOffset.UTC);
    }
}
