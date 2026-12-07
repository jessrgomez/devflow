package com.devflow.sprint;

import com.devflow.common.TimeSource;
import com.devflow.project.ProjectService;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** The dashboard's sprint panel, and the sprints a Sprint Review can be about. */
@RestController
public class SprintController {

    public record SprintResponse(String id, String projectId, String name, String goal, LocalDate startDate,
            LocalDate endDate) {

        static SprintResponse from(Sprint sprint) {
            return new SprintResponse(sprint.getId(), sprint.getProjectId(), sprint.getName(), sprint.getGoal(),
                    sprint.getStartDate(), sprint.getEndDate());
        }
    }

    private final SprintRepository sprints;
    private final ProjectService projects;
    private final TimeSource time;

    public SprintController(SprintRepository sprints, ProjectService projects, TimeSource time) {
        this.sprints = sprints;
        this.projects = projects;
        this.time = time;
    }

    /**
     * The project's sprints, the latest to start first (the Sprint Review's sprint picker). Sprints
     * are read-only in DevFlow: there's no sprint planning yet, so this lists the sprints that exist.
     */
    @GetMapping("/api/projects/{projectId}/sprints")
    public List<SprintResponse> list(@PathVariable String projectId) {
        projects.requireVisible(projectId);
        return sprints.findByProjectIdOrderByStartDateDesc(projectId).stream().map(SprintResponse::from).toList();
    }

    /** The sprint running today, or 204 No Content when there is none (the dashboard shows its empty state). */
    @GetMapping("/api/projects/{projectId}/sprints/current")
    public ResponseEntity<SprintResponse> current(@PathVariable String projectId) {
        projects.requireVisible(projectId);
        return sprints.findRunningOn(projectId, time.todayUtc())
                .map(SprintResponse::from)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }
}
