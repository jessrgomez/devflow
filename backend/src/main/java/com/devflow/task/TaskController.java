package com.devflow.task;

import com.devflow.common.PatchBody;
import com.devflow.common.Versions;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** taskService.js */
@RestController
@RequestMapping("/api")
public class TaskController {

    private final TaskService tasks;

    public TaskController(TaskService tasks) {
        this.tasks = tasks;
    }

    @GetMapping("/projects/{projectId}/tasks")
    public List<TaskResponse> listForProject(@PathVariable String projectId) {
        return tasks.listForProject(projectId);
    }

    @GetMapping("/tasks")
    public List<TaskResponse> listAssigned(@RequestParam String assigneeId) {
        return tasks.listAssignedTo(assigneeId);
    }

    @PostMapping("/projects/{projectId}/tasks")
    @ResponseStatus(HttpStatus.CREATED)
    public TaskResponse create(@PathVariable String projectId, @RequestBody TaskRequest request) {
        return tasks.create(projectId, request);
    }

    /** If-Match (optional): the task's version the change was made from; outdated -> 409 version_conflict. */
    @PatchMapping("/tasks/{taskId}")
    public TaskResponse update(@PathVariable String taskId, @RequestBody Map<String, Object> changes,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        return tasks.update(taskId, new PatchBody(changes), Versions.fromIfMatch(ifMatch));
    }
}
