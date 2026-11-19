package com.devflow.task;

import com.devflow.activity.ActivityService;
import com.devflow.auth.AccessPolicy;
import com.devflow.auth.ProjectPermission;
import com.devflow.activity.Activity;
import com.devflow.common.ConflictException;
import com.devflow.common.CurrentUser;
import com.devflow.common.ForbiddenException;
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
import com.devflow.project.ProjectService;
import com.devflow.release.Release;
import com.devflow.release.ReleaseRepository;
import com.devflow.user.User;
import com.devflow.user.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tasks: numbering (WEB-152 -> WEB-153), the activity feed entries for each
 * change, and the notification when a task is assigned to someone.
 */
@Service
public class TaskService {

    /** Shown when someone without tasks.assign assigns work to another person (also used by the QA handoff). */
    /** New stories and tasks start before review and QA. */
    static final Set<String> NEW_TASK_STATUSES = Set.of(TaskMeta.TODO, "in_progress");

    public static final String ASSIGN_MESSAGE = "Only the project’s Project Manager, Team Lead or Tech Lead can assign work to someone else. You can assign it to yourself.";

    private final TaskRepository tasks;
    private final ProjectService projects;
    private final UserRepository users;
    private final ActivityService activity;
    private final NotificationService notifications;
    private final CurrentUser currentUser;
    private final TimeSource time;
    private final AccessPolicy access;
    private final LiveUpdates live;
    private final ReleaseRepository releases;
    private final ApplicationEventPublisher events;
    private final EntityManager entityManager;

    /** Published in the creating transaction, so the bug tracker can add a new bug's details. */
    public record TaskCreated(Task task) {
    }

    public TaskService(TaskRepository tasks, ProjectService projects, UserRepository users, ActivityService activity,
            NotificationService notifications, CurrentUser currentUser, TimeSource time, AccessPolicy access,
            LiveUpdates live, ReleaseRepository releases, ApplicationEventPublisher events,
            EntityManager entityManager) {
        this.tasks = tasks;
        this.projects = projects;
        this.users = users;
        this.activity = activity;
        this.notifications = notifications;
        this.currentUser = currentUser;
        this.time = time;
        this.access = access;
        this.live = live;
        this.releases = releases;
        this.events = events;
        this.entityManager = entityManager;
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

    /** The task, if the signed-in user may see its project (404 / 403 otherwise). */
    @Transactional(readOnly = true)
    public Task requireVisible(String taskId) {
        Task task = require(taskId);
        projects.requireVisible(task.getProjectId());
        return task;
    }

    @Transactional(readOnly = true)
    public List<TaskResponse> listForProject(String projectId) {
        Project project = projects.requireVisible(projectId);
        boolean seesBugs = access.has(project, ProjectPermission.VIEW_BUGS);
        return tasks.findByProjectIdOrderByNumberAsc(projectId).stream()
                .filter(task -> seesBugs || !TaskMeta.BUG.equals(task.getType())) // bugs: Issues & Bugs' to show
                .map(TaskResponse::from)
                .toList();
    }

    /** Tasks assigned to this user in the projects the signed-in user can see, most recently updated first. */
    @Transactional(readOnly = true)
    public List<TaskResponse> listAssignedTo(String userId) {
        Set<String> visible = Set.copyOf(projects.visibleProjectIds());
        Set<String> bugsVisible = Set.copyOf(projects.visibleProjectIds(ProjectPermission.VIEW_BUGS));
        return tasks.findByAssigneeIdOrderByUpdatedAtDesc(userId).stream()
                .filter(task -> visible.contains(task.getProjectId()))
                .filter(task -> !TaskMeta.BUG.equals(task.getType()) || bugsVisible.contains(task.getProjectId()))
                .map(TaskResponse::from)
                .toList();
    }

    /**
     * One task, if the signed-in user can see it as in the project's list (a bug also needs
     * bugs.view). Otherwise 404, as for a task that doesn't exist.
     */
    @Transactional(readOnly = true)
    public TaskResponse get(String taskId) {
        Task task = require(taskId);
        Project project = projects.require(task.getProjectId());
        if (!access.canView(project)
                || (TaskMeta.BUG.equals(task.getType()) && !access.has(project, ProjectPermission.VIEW_BUGS))) {
            throw new NotFoundException("This task no longer exists.");
        }
        return TaskResponse.from(task);
    }

    /** {@code recordedAt}: the Recorded-At header, for the due date check (see TaskValidator.earliestDueDate). */
    @Transactional
    public TaskResponse create(String projectId, TaskRequest request, String recordedAt) {
        return TaskResponse.from(createTask(projectId, request, recordedAt));
    }

    /** Creates a task (new tasks start in the backlog, with no sprint) and returns the saved entity. */
    @Transactional
    public Task createTask(String projectId, TaskRequest request) {
        return createTask(projectId, request, null);
    }

    private Task createTask(String projectId, TaskRequest request, String recordedAt) {
        Project project = projects.requireForUpdate(projectId);
        access.requireWorkIn(project);
        TaskValidator.Values values = TaskValidator.Values.of(request);
        if (TaskMeta.BUG.equals(values.type())) {
            access.require(project, ProjectPermission.CREATE_BUGS, "You can’t report bugs in this project.");
        } else {
            access.require(project, ProjectPermission.CREATE_TASKS, "You can’t create tasks in this project.");
        }
        TaskValidator.validate(values, true, earliestDueDate(recordedAt), project.getMemberIds(), null).throwIfAny();
        if (TaskMeta.BUG.equals(values.type()) && !TaskMeta.TODO.equals(values.status())) {
            throw ValidationException.of("status", "New bugs start in To do (Open) and move through the bug workflow.");
        }
        if (!NEW_TASK_STATUSES.contains(values.status())) {
            throw ValidationException.of("status",
                    "New tasks start in To do or In progress, then go through review and QA.");
        }
        checkAssignee(values.assigneeId(), null);
        checkAssignment(project, values.type(), values.assigneeId(), null);

        int number = tasks.findMaxNumber(projectId) + 1;
        Task task = new Task(Ids.newId("t"), projectId, number, project.getKey() + "-" + number, currentUser.id(),
                time.now());
        task.apply(values, task.getCreatedAt());
        tasks.saveAndFlush(task); // gives it version 0
        events.publishEvent(new TaskCreated(task));

        activity.record(projectId, "created", "created", task.getKey(), "“" + task.getTitle() + "”");
        notifyAssignee(task);
        live.taskSaved(TaskResponse.from(task));
        return task;
    }

    @Transactional
    public TaskResponse update(String taskId, PatchBody changes) {
        return update(taskId, changes, null);
    }

    /**
     * Changes any subset of the create fields, plus releaseId (the release the task
     * ships in, or null). Fields left out of the body keep their value.
     *
     * The task is locked while it changes, so edits made at the same moment apply one after the
     * other, each to the latest fields. With {@code expectedVersion} (If-Match: the version the
     * client edited), the change is refused with 409 when the task has been saved since.
     */
    @Transactional
    public TaskResponse update(String taskId, PatchBody changes, Long expectedVersion) {
        Task task = tasks.findByIdForUpdate(taskId)
                .orElseThrow(() -> new NotFoundException("This task no longer exists."));
        Project project = projects.require(task.getProjectId());
        access.requireWorkIn(project);
        requireUpdate(project, task.getType());
        if (expectedVersion != null && !expectedVersion.equals(task.getVersion())) {
            throw ConflictException.outdated(task.getKey() + " was changed by someone else after you opened it, so "
                    + "your changes weren’t saved. Check the latest version, then make your change again.",
                    TaskResponse.from(task));
        }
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
        if (!Objects.equals(values.type(), task.getType())) {
            requireUpdate(project, values.type());
        }
        checkBugWorkflow(task, values);
        checkTaskWorkflow(project, task, values.status());
        String releaseId = Text.trimToNull(changes.string("releaseId", task.getReleaseId()));
        if (!Objects.equals(releaseId, task.getReleaseId())) {
            checkReleaseChange(task, releaseId);
            task.setReleaseId(releaseId, time.now());
        }
        return TaskResponse.from(save(task, values));
    }

    /** Moves a task to another status, with the usual activity entry (used by the QA bug handoff). */
    @Transactional
    public Task changeStatus(Task task, String status) {
        return save(task, withStatus(TaskValidator.Values.of(task), status));
    }

    /**
     * Puts a bug in the board column of its new workflow status (BugService has checked the
     * step and records its own activity entry).
     */
    @Transactional
    public Task moveBug(Task task, String status) {
        task.apply(withStatus(TaskValidator.Values.of(task), status), time.now());
        tasks.flush(); // the new version, for the live update
        live.taskSaved(TaskResponse.from(task));
        return task;
    }

    /**
     * Locks the task until the transaction ends and reads it again as last saved, in place of what
     * this transaction read before (BugService reads a bug before taking its lock), so its version
     * can be compared under the lock.
     */
    @Transactional
    public Task lockLatest(Task task) {
        entityManager.refresh(task, LockModeType.PESSIMISTIC_WRITE);
        return task;
    }

    /** Gives the task a new version without changing its fields (e.g. files attached to its bug). */
    @Transactional
    public Task touch(Task task) {
        task.touch(time.now());
        tasks.flush(); // the new version, for the answer and the live update
        live.taskSaved(TaskResponse.from(task));
        return task;
    }

    private Task save(Task task, TaskValidator.Values values) {
        Project project = projects.require(task.getProjectId());
        TaskValidator.validate(values, false, earliestDueDate(null), project.getMemberIds(), task.getAssigneeId())
                .throwIfAny();
        checkAssignee(values.assigneeId(), task.getAssigneeId());
        checkAssignment(project, values.type(), values.assigneeId(), task.getAssigneeId());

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
        tasks.flush(); // the new version, for the answer and the live update
        live.taskSaved(TaskResponse.from(task));
        return task;
    }

    /**
     * A bug's status follows the bug workflow (Issues & Bugs), where each step has its own
     * rules, so the board and the task form can't move it. A task can't turn into a bug or
     * stop being one either: bugs have details and a history that tasks don't.
     */
    private static void checkBugWorkflow(Task task, TaskValidator.Values values) {
        boolean isBug = TaskMeta.BUG.equals(task.getType());
        if (isBug != TaskMeta.BUG.equals(values.type())) {
            throw ValidationException.of("type", isBug
                    ? task.getKey() + " is tracked as a bug, so its type can’t change."
                    : "A task can’t become a bug. Report the bug in Issues & Bugs instead.");
        }
        if (isBug && !task.getStatus().equals(values.status())) {
            throw ValidationException.of("status", task.getKey()
                    + " is a bug: move it through the bug workflow in Issues & Bugs.");
        }
    }

    /** A task's status follows the development flow (TaskWorkflow); bugs have their own. */
    private void checkTaskWorkflow(Project project, Task task, String status) {
        if (TaskMeta.BUG.equals(task.getType()) || task.getStatus().equals(status)) {
            return;
        }
        String denial = TaskWorkflow.denial(status, new TaskWorkflow.Actor(currentUser.id(), access.accessIn(project)),
                stateFromHistory(task));
        if (denial != null) {
            throw new ForbiddenException(denial);
        }
    }

    /**
     * Who sent the task to review (its implementers) and who passed its review, from the forward
     * moves in its history: a move back (changes requested, QA failed) makes nobody an implementer.
     */
    private TaskWorkflow.TaskState stateFromHistory(Task task) {
        Map<String, String> statusByLabel = new HashMap<>();
        TaskMeta.STATUS_LABELS.forEach((key, label) -> statusByLabel.put("to " + label, key));
        Set<String> implementers = new HashSet<>();
        Set<String> reviewers = new HashSet<>();
        String previous = null;
        for (Activity move : activity.statusMoves(task.getProjectId(), task.getKey())) {
            String to = "completed".equals(move.getType()) ? TaskMeta.DONE : statusByLabel.get(move.getDetail());
            if (to == null) {
                continue;
            }
            boolean forward = previous == null
                    || TaskWorkflow.ORDER.indexOf(to) == TaskWorkflow.ORDER.indexOf(previous) + 1;
            if (forward && move.getActorId() != null) {
                if ("in_review".equals(to)) {
                    implementers.add(move.getActorId());
                } else if ("qa".equals(to)) {
                    reviewers.add(move.getActorId());
                }
            }
            previous = to;
        }
        return new TaskWorkflow.TaskState(task.getStatus(), task.getAssigneeId(), implementers, reviewers);
    }

    /** Editing a task needs tasks.update, editing a bug bugs.update. */
    private void requireUpdate(Project project, String type) {
        if (TaskMeta.BUG.equals(type)) {
            access.require(project, ProjectPermission.UPDATE_BUGS, "You can’t edit bugs in this project.");
        } else {
            access.require(project, ProjectPermission.UPDATE_TASKS, "You can’t edit tasks in this project.");
        }
    }

    /**
     * Giving work to someone else (or taking it from them) needs tasks.assign (bugs.assign for a
     * bug) in the project: its Project Manager, Team Lead or Tech Lead, managers and admins.
     * Ownership: anyone who can edit it can take work themselves or give up their own, unless
     * assigning is restricted for them.
     */
    private void checkAssignment(Project project, String type, String assigneeId, String previousAssigneeId) {
        if (Objects.equals(assigneeId, previousAssigneeId)) {
            return;
        }
        String me = currentUser.id();
        boolean onlyMe = (assigneeId == null || assigneeId.equals(me))
                && (previousAssigneeId == null || previousAssigneeId.equals(me));
        boolean bug = TaskMeta.BUG.equals(type);
        access.requireOrOwns(project, bug ? ProjectPermission.ASSIGN_BUGS : ProjectPermission.ASSIGN_TASKS, onlyMe,
                bug ? ProjectPermission.UPDATE_BUGS : ProjectPermission.UPDATE_TASKS, ASSIGN_MESSAGE);
    }

    /**
     * Deactivated and removed people, and viewers, can't be given work (whatever their project role:
     * the account comes first); a task they already have keeps its assignee (history).
     */
    private void checkAssignee(String assigneeId, String currentAssigneeId) {
        if (assigneeId == null || assigneeId.equals(currentAssigneeId)) {
            return;
        }
        User assignee = users.findById(assigneeId).orElse(null);
        if (assignee == null || assignee.isRemoved()) {
            throw ValidationException.of("assigneeId", "Choose someone on this project.");
        }
        if (!assignee.isActive()) {
            throw ValidationException.of("assigneeId", assignee.getName()
                    + "’s account is deactivated, so they can’t take new work. Choose someone else.");
        }
        if (!access.roleWorks(assignee.getRole())) {
            throw ValidationException.of("assigneeId", assignee.getName() + "’s workspace role (" + assignee.getRole().value()
                    + ") is read-only, so they can’t take work. Choose someone else.");
        }
    }

    /** Tasks move between the project's planned releases; a release that shipped keeps its tasks. */
    private void checkReleaseChange(Task task, String releaseId) {
        boolean inShippedRelease = task.getReleaseId() != null
                && releases.findById(task.getReleaseId()).map(Release::isReleased).orElse(false);
        if (inShippedRelease) {
            throw ValidationException.of("releaseId", task.getKey() + " shipped in a release, so it stays in it.");
        }
        if (releaseId == null) {
            return;
        }
        Release release = releases.findById(releaseId)
                .filter(candidate -> candidate.getProjectId().equals(task.getProjectId()))
                .orElseThrow(() -> ValidationException.of("releaseId", "Choose a release of this project."));
        if (release.isReleased()) {
            throw ValidationException.of("releaseId",
                    "Release " + release.getVersion() + " has shipped. Choose a planned release.");
        }
    }

    private void notifyAssignee(Task task) {
        NotificationSubject subject = TaskMeta.BUG.equals(task.getType()) ? NotificationSubject.bug(task.getKey())
                : NotificationSubject.task(task.getKey());
        notifications.notify(task.getAssigneeId(), "assigned", task.getProjectId(), "assigned you", task.getKey(),
                null, subject);
    }

    private String userName(String userId) {
        return userId == null ? "nobody" : users.findById(userId).map(User::getName).orElse("nobody");
    }

    /*
     * The form stops new tasks being due before the user's own today. The server
     * can't know the user's time zone, and a calendar date somewhere on Earth can
     * be a day behind UTC, so it only rejects dates before yesterday (UTC). A change made
     * offline counts from when it was made (Recorded-At), within limits.
     */
    private LocalDate earliestDueDate(String recordedAt) {
        return TaskValidator.earliestDueDate(time.now(), recordedAt);
    }

    private static TaskValidator.Values withStatus(TaskValidator.Values values, String status) {
        return new TaskValidator.Values(values.title(), values.description(), values.type(), status,
                values.priority(), values.assigneeId(), values.dueDate(), values.storyPoints());
    }
}
