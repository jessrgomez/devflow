package com.devflow.handoff;

import com.devflow.activity.ActivityService;
import com.devflow.auth.AccessPolicy;
import com.devflow.auth.ProjectPermission;
import com.devflow.common.CurrentUser;
import com.devflow.common.TimeSource;
import com.devflow.common.ValidationException;
import com.devflow.live.LiveUpdates;
import com.devflow.project.Project;
import com.devflow.project.ProjectService;
import com.devflow.task.TaskMeta;
import com.devflow.task.TaskRepository;
import com.devflow.task.TaskResponse;
import com.devflow.task.TaskService;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dev → QA handoffs (Phase 10): before QA tests a story or task, the developer says what changed,
 * how to test it and where. Anyone who can see the task reads it; anyone who may edit tasks in the
 * project (tasks.update, and works in it) writes it, usually the assignee as they send it to
 * review. Writing it again replaces it. Bugs have none: their report already says how to
 * reproduce them.
 */
@Service
public class HandoffService {

    static final String BUG_MESSAGE = "Bugs carry their own steps to reproduce, so they don’t need a QA handoff.";

    private final TaskHandoffRepository handoffs;
    private final TaskService tasks;
    private final TaskRepository taskRepository;
    private final ProjectService projects;
    private final AccessPolicy access;
    private final ActivityService activity;
    private final CurrentUser currentUser;
    private final TimeSource time;
    private final LiveUpdates live;

    public HandoffService(TaskHandoffRepository handoffs, TaskService tasks, TaskRepository taskRepository,
            ProjectService projects, AccessPolicy access, ActivityService activity, CurrentUser currentUser,
            TimeSource time, LiveUpdates live) {
        this.handoffs = handoffs;
        this.tasks = tasks;
        this.taskRepository = taskRepository;
        this.projects = projects;
        this.access = access;
        this.activity = activity;
        this.currentUser = currentUser;
        this.time = time;
        this.live = live;
    }

    /** The task's handoff, if one was written (none for a bug). 404 for a task you can't see. */
    @Transactional(readOnly = true)
    public Optional<HandoffResponse> forTask(String taskId) {
        TaskResponse task = tasks.get(taskId);
        if (TaskMeta.BUG.equals(task.type())) {
            return Optional.empty();
        }
        return handoffs.findById(taskId).map(HandoffResponse::from);
    }

    /** The project's handoffs (stories and tasks only), for the Delivery page. */
    @Transactional(readOnly = true)
    public List<HandoffResponse> forProject(String projectId) {
        projects.requireVisible(projectId);
        Set<String> bugIds = taskRepository.findByProjectIdOrderByNumberAsc(projectId).stream()
                .filter(task -> TaskMeta.BUG.equals(task.getType()))
                .map(task -> task.getId())
                .collect(Collectors.toSet());
        return handoffs.findByProjectId(projectId).stream()
                .filter(handoff -> !bugIds.contains(handoff.getTaskId()))
                .map(HandoffResponse::from)
                .toList();
    }

    /** Writes (or replaces) the task's handoff. */
    @Transactional
    public HandoffResponse write(String taskId, HandoffRequest request) {
        TaskResponse task = tasks.get(taskId);
        Project project = projects.require(task.projectId());
        access.requireWorkIn(project);
        access.require(project, ProjectPermission.UPDATE_TASKS, "You can’t edit tasks in this project.");
        if (TaskMeta.BUG.equals(task.type())) {
            throw ValidationException.of("task", BUG_MESSAGE);
        }
        HandoffValidator.Values values = HandoffValidator.Values.of(request);
        HandoffValidator.validate(values).throwIfAny();

        TaskHandoff handoff = handoffs.findById(taskId).orElseGet(() -> new TaskHandoff(task.id(), task.projectId()));
        boolean first = handoff.getWrittenAt() == null;
        handoff.write(values, currentUser.id(), time.now());
        handoffs.save(handoff);
        if (first) {
            activity.record(task.projectId(), "handoff", "handed over", task.key(), "to QA");
        } else {
            activity.record(task.projectId(), "handoff", "updated the QA handoff of", task.key(), null);
        }

        HandoffResponse saved = HandoffResponse.from(handoff);
        live.handoffSaved(saved);
        return saved;
    }
}
