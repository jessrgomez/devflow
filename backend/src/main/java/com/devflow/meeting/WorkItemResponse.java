package com.devflow.meeting;

import java.time.Instant;
import java.time.LocalDate;

/**
 * A task, story or bug linked to a meeting, as "Related Tasks &amp; Issues" shows it.
 *   status     the task's board status (todo, in_progress, ...)
 *   bugStatus  a bug's own status (open, triaged, ...); null for tasks and stories
 *   severity   a bug's severity; null for tasks and stories
 *   linkedBy, linkedAt  who linked it to the meeting, and when
 */
public record WorkItemResponse(String taskId, String projectId, String key, String title, String type, String status,
        String bugStatus, String priority, String severity, String assigneeId, LocalDate dueDate, String linkedBy,
        Instant linkedAt) {
}
