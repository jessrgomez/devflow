package com.devflow.integration;

import com.devflow.auth.ProjectPermission;
import com.devflow.project.ProjectService;
import com.devflow.task.TaskService;
import java.util.List;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Commits and pull requests linked to tasks (releaseService.js), newest activity first. */
@RestController
@RequestMapping("/api")
public class GitLinkController {

    private final GitLinkRepository links;
    private final ProjectService projects;
    private final TaskService tasks;

    public GitLinkController(GitLinkRepository links, ProjectService projects, TaskService tasks) {
        this.links = links;
        this.projects = projects;
        this.tasks = tasks;
    }

    @GetMapping("/projects/{projectId}/git-links")
    @Transactional(readOnly = true)
    public List<GitLinkResponse> forProject(@PathVariable String projectId) {
        projects.requireVisible(projectId, ProjectPermission.VIEW_RELEASES);
        return links.findByProjectIdOrderByUpdatedAtDesc(projectId).stream().map(GitLinkResponse::from).toList();
    }

    @GetMapping("/tasks/{taskId}/git-links")
    @Transactional(readOnly = true)
    public List<GitLinkResponse> forTask(@PathVariable String taskId) {
        com.devflow.task.Task task = tasks.requireVisible(taskId);
        projects.requireVisible(task.getProjectId(), ProjectPermission.VIEW_RELEASES);
        if (com.devflow.task.TaskMeta.BUG.equals(task.getType())) {
            projects.requireVisible(task.getProjectId(), ProjectPermission.VIEW_BUGS);
        }
        return links.findByTaskIdOrderByUpdatedAtDesc(taskId).stream().map(GitLinkResponse::from).toList();
    }
}
