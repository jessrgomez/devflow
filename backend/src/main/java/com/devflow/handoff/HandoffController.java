package com.devflow.handoff;

import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** handoffService.js */
@RestController
@RequestMapping("/api")
public class HandoffController {

    private final HandoffService handoffs;

    public HandoffController(HandoffService handoffs) {
        this.handoffs = handoffs;
    }

    /** 204 when nobody has written one yet. */
    @GetMapping("/tasks/{taskId}/handoff")
    public ResponseEntity<HandoffResponse> forTask(@PathVariable String taskId) {
        return handoffs.forTask(taskId).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PutMapping("/tasks/{taskId}/handoff")
    public HandoffResponse write(@PathVariable String taskId, @RequestBody HandoffRequest request) {
        return handoffs.write(taskId, request);
    }

    @GetMapping("/projects/{projectId}/handoffs")
    public List<HandoffResponse> forProject(@PathVariable String projectId) {
        return handoffs.forProject(projectId);
    }
}
