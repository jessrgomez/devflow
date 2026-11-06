package com.devflow.integration;

import com.devflow.auth.AccessPolicy;
import com.devflow.auth.ProjectPermission;
import com.devflow.project.Project;
import com.devflow.project.ProjectService;
import com.devflow.task.Task;
import com.devflow.task.TaskMeta;
import com.devflow.task.TaskRepository;
import com.devflow.task.TaskService;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Commits and pull requests linked to tasks (releaseService.js), newest activity first. Links of a
 * bug are only for those who can see the project's Issues & Bugs.
 */
@RestController
@RequestMapping("/api")
public class GitLinkController {

    private final GitLinkRepository links;
    private final ProjectService projects;
    private final TaskService tasks;
    private final TaskRepository taskRepository;
    private final AccessPolicy access;

    public GitLinkController(GitLinkRepository links, ProjectService projects, TaskService tasks,
            TaskRepository taskRepository, AccessPolicy access) {
        this.links = links;
        this.projects = projects;
        this.tasks = tasks;
        this.taskRepository = taskRepository;
        this.access = access;
    }

    @GetMapping("/projects/{projectId}/git-links")
    @Transactional(readOnly = true)
    public List<GitLinkResponse> forProject(@PathVariable String projectId) {
        Project project = projects.requireVisible(projectId, ProjectPermission.VIEW_RELEASES);
        List<GitLink> found = links.findByProjectIdOrderByUpdatedAtDesc(projectId);
        if (!access.canViewModule(project, ProjectPermission.VIEW_BUGS)) {
            Set<String> bugIds = taskRepository.findByProjectIdOrderByNumberAsc(projectId).stream()
                    .filter(task -> TaskMeta.BUG.equals(task.getType())).map(Task::getId).collect(Collectors.toSet());
            found = found.stream().filter(link -> link.getTaskId() == null || !bugIds.contains(link.getTaskId())).toList();
        }
        return found.stream().map(GitLinkResponse::from).toList();
    }

    @GetMapping("/tasks/{taskId}/git-links")
    @Transactional(readOnly = true)
    public List<GitLinkResponse> forTask(@PathVariable String taskId) {
        Task task = tasks.requireVisible(taskId);
        projects.requireVisible(task.getProjectId(), ProjectPermission.VIEW_RELEASES);
        if (TaskMeta.BUG.equals(task.getType())) {
            projects.requireVisible(task.getProjectId(), ProjectPermission.VIEW_BUGS);
        }
        return links.findByTaskIdOrderByUpdatedAtDesc(taskId).stream().map(GitLinkResponse::from).toList();
    }
}
