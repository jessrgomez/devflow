package com.devflow.task;

/**
 * POST /api/projects/{projectId}/tasks body (taskValidation.toTaskPayload).
 * dueDate is "YYYY-MM-DD" or null; it stays text so a bad date gets the form's message.
 */
public record TaskRequest(String title, String description, String type, String status, String priority,
        String assigneeId, String dueDate, Integer storyPoints) {
}
