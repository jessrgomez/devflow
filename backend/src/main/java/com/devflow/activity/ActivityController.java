package com.devflow.activity;

import com.devflow.auth.ProjectPermission;
import com.devflow.project.ProjectService;
import java.util.List;
import java.util.Set;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The dashboard's activity feed. */
@RestController
public class ActivityController {

    private final ActivityService activity;
    private final ProjectService projects;

    public ActivityController(ActivityService activity, ProjectService projects) {
        this.activity = activity;
        this.projects = projects;
    }

    /** Newest first; {@code limit} is 1 to 100. */
    @GetMapping("/api/projects/{projectId}/activity")
    public List<ActivityResponse> latest(@PathVariable String projectId,
            @RequestParam(defaultValue = "" + ActivityService.DEFAULT_LIMIT) int limit) {
        projects.requireVisible(projectId);
        Set<ProjectPermission> permissions = projects.myPermissionSets().getOrDefault(projectId, Set.of());
        return activity.latest(projectId, limit, permissions);
    }
}
