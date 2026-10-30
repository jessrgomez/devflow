package com.devflow.project;

import com.devflow.common.PatchBody;
import com.devflow.user.UserResponse;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** workspaceService.fetchProjects, projectService.js and the dashboard's member list. */
@RestController
@RequestMapping("/api/projects")
public class ProjectController {

    private final ProjectService projects;

    public ProjectController(ProjectService projects) {
        this.projects = projects;
    }

    @GetMapping
    public List<ProjectResponse> list() {
        return projects.list();
    }

    /** Your permissions in each project you can see: { projectId: ["projects.view", "tasks.update", ...] }. */
    @GetMapping("/permissions")
    public Map<String, List<String>> permissions() {
        return projects.myPermissions();
    }

    @GetMapping("/stats")
    public List<ProjectStatsResponse> stats() {
        return projects.stats();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProjectResponse create(@RequestBody ProjectRequest request) {
        return projects.create(request);
    }

    @PatchMapping("/{projectId}")
    public ProjectResponse update(@PathVariable String projectId, @RequestBody Map<String, Object> changes) {
        return projects.update(projectId, new PatchBody(changes));
    }

    /** Members and project roles (managers, admins, and the project's Project Manager or Team Lead). */
    @PutMapping("/{projectId}/members")
    public ProjectResponse updateMembers(@PathVariable String projectId, @RequestBody ProjectMembersRequest request) {
        return projects.updateMembers(projectId, request);
    }

    @GetMapping("/{projectId}/members")
    public List<UserResponse> members(@PathVariable String projectId) {
        return projects.members(projectId);
    }
}
