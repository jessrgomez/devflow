package com.devflow.task;

import com.devflow.activity.ActivityService;
import com.devflow.auth.AccessPolicy;
import com.devflow.common.CurrentUser;
import com.devflow.common.Ids;
import com.devflow.common.NotFoundException;
import com.devflow.common.PatchBody;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.live.LiveUpdates;
import com.devflow.notification.NotificationService;
import com.devflow.notification.NotificationSubject;
import com.devflow.project.Project;
import com.devflow.project.ProjectService;
import com.devflow.user.User;
import com.devflow.user.UserRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tasks: numbering (WEB-152 -> WEB-153), the activity feed entries for each
 * change, and the notification when a task is assigned to someone.
 */
@Service
public class TaskService {

    private final TaskRepository tasks;
    private final ProjectService projects;
    private final UserRepository users;
    private final ActivityService activity;
    private final NotificationService notifications;
    private final CurrentUser currentUser;
    private final TimeSource time;
    private final AccessPolicy access;
    private final LiveUpdates live;

    public TaskService(TaskRepository tasks, ProjectService projects, UserRepository users, ActivityService activity,
            NotificationService notifications, CurrentUser currentUser, TimeSource time, AccessPolicy access,
            LiveUpdates live) {
        this.tasks = tasks;
        this.projects = projects;
        this.users = users;
        this.activity = activity;
        this.notifications = notifications;
        this.currentUser = currentUser;
        this.time = time;
        this.access = access;
        this.live = live;
    }

    /** The task, or a 404. */
    @Transactional(readOnly = true)
    public Task require(String taskId) {
        return find(taskId).orElseThrow(() -> new NotFoundException("This task no longer exists."));
    }

    @Transactional(readOnly = true)
    public Optional<Task> find(String taskId) {
        return tasks.findById(taskId);
    }

    @Transactional(readOnly = true)
    public List<TaskResponse> listForProject(String projectId) {
        projects.require(projectId);
        return tasks.findByProjectIdOrderByNumberAsc(projectId).stream().map(TaskResponse::from).toList();
    }

    /** Tasks assigned to this user in every project, most recently updated first. */
    @Transactional(readOnly = true)
    public List<TaskResponse> listAssignedTo(String userId) {
        return tasks.findByAssigneeIdOrderByUpdatedAtDesc(userId).stream().map(TaskResponse::from).toList();
    }

    @Transactional
    public TaskResponse create(String projectId, TaskRequest request) {
        return TaskResponse.from(createTask(projectId, request));
    }

    /** Creates a task (new tasks start in the backlog, with no sprint) and returns the saved entity. */
    @Transactional
    public Task createTask(String projectId, TaskRequest request) {
        Project project = projects.requireForUpdate(projectId);
        access.requireWorkIn(project);
        TaskValidator.Values values = TaskValidator.Values.of(request);
        TaskValidator.validate(values, true, earliestDueDate(), project.getMemberIds(), null).throwIfAny();

        int number = tasks.findMaxNumber(projectId) + 1;
        Task task = new Task(Ids.newId("t"), projectId, number, project.getKey() + "-" + number, currentUser.id(),
                time.now());
        task.apply(values, task.getCreatedAt());
        tasks.save(task);

        activity.record(projectId, "created", "created", task.getKey(), "“" + task.getTitle() + "”");
        notifyAssignee(task);
        live.taskSaved(TaskResponse.from(task));
        return task;
    }

    /** Changes any subset of the create fields. Fields left out of the body keep their value. */
    @Transactional
    public TaskResponse update(String taskId, PatchBody changes) {
        Task task = require(taskId);
        access.requireWorkIn(projects.require(task.getProjectId()));
        TaskValidator.Values current = TaskValidator.Values.of(task);
        TaskValidator.Values values = new TaskValidator.Values(
                Text.trim(changes.string("title", current.title())),
                Text.trim(changes.string("description", current.description())),
                changes.string("type", current.type()),
                changes.string("status", current.status()),
                changes.string("priority", current.priority()),
                Text.trimToNull(changes.string("assigneeId", current.assigneeId())),
                Text.trimToNull(changes.string("dueDate", current.dueDate())),
                changes.integer("storyPoints", current.storyPoints()));
        return TaskResponse.from(save(task, values));
    }

    /** Moves a task to another status, with the usual activity entry (used by the QA bug handoff). */
    @Transactional
    public Task changeStatus(Task task, String status) {
        return save(task, withStatus(TaskValidator.Values.of(task), status));
    }

    private Task save(Task task, TaskValidator.Values values) {
        Project project = projects.require(task.getProjectId());
        TaskValidator.validate(values, false, earliestDueDate(), project.getMemberIds(), task.getAssigneeId())
                .throwIfAny();

        String statusBefore = task.getStatus();
        String assigneeBefore = task.getAssigneeId();
        task.apply(values, time.now());

        boolean assigneeChanged = !Objects.equals(assigneeBefore, task.getAssigneeId());
        if (!statusBefore.equals(task.getStatus())) {
            boolean isDone = TaskMeta.DONE.equals(task.getStatus());
            activity.record(task.getProjectId(), isDone ? "completed" : "status_change", isDone ? "completed" : "moved",
                    task.getKey(), isDone ? null : "to " + TaskMeta.STATUS_LABELS.get(task.getStatus()));
        } else if (assigneeChanged) {
            activity.record(task.getProjectId(), "assigned", "assigned", task.getKey(),
                    "to " + userName(task.getAssigneeId()));
        } else {
            activity.record(task.getProjectId(), "updated", "updated", task.getKey(), null);
        }
        if (assigneeChanged) {
            notifyAssignee(task);
        }
        live.taskSaved(TaskResponse.from(task));
        return task;
    }

    private void notifyAssignee(Task task) {
        notifications.notify(task.getAssigneeId(), "assigned", task.getProjectId(), "assigned you", task.getKey(),
                null, NotificationSubject.task(task.getKey()));
    }

    private String userName(String userId) {
        return userId == null ? "nobody" : users.findById(userId).map(User::getName).orElse("nobody");
    }

    /*
     * The form stops new tasks being due before the user's own today. The server
     * can't know the user's time zone, and a calendar date somewhere on Earth can
     * be a day behind UTC, so it only rejects dates before yesterday (UTC).
     */
    private LocalDate earliestDueDate() {
        return time.todayUtc().minusDays(1);
    }

    private static TaskValidator.Values withStatus(TaskValidator.Values values, String status) {
        return new TaskValidator.Values(values.title(), values.description(), values.type(), status,
                values.priority(), values.assigneeId(), values.dueDate(), values.storyPoints());
    }
}
