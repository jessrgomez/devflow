package com.devflow.task;

import java.time.Instant;
import java.time.LocalDate;

public record TaskResponse(String id, String key, String projectId, String sprintId, String releaseId, String title,
        String description, String type, String status, String priority, String assigneeId, LocalDate dueDate,
        Integer storyPoints, String reporterId, Instant createdAt, Instant updatedAt, Long version) {

    public static TaskResponse from(Task task) {
        return new TaskResponse(task.getId(), task.getKey(), task.getProjectId(), task.getSprintId(),
                task.getReleaseId(), task.getTitle(), task.getDescription(), task.getType(), task.getStatus(),
                task.getPriority(), task.getAssigneeId(), task.getDueDate(), task.getStoryPoints(),
                task.getReporterId(), task.getCreatedAt(), task.getUpdatedAt(), task.getVersion());
    }
}
