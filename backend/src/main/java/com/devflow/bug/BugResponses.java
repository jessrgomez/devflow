package com.devflow.bug;

import com.devflow.task.Task;
import java.time.Instant;
import java.util.List;

/** The JSON shapes of bugService.js. */
public final class BugResponses {

    private BugResponses() {
    }

    /**
     * A row of the bug list (and the data of the "bug.saved" live event). version is its task's: the
     * one to send back as If-Match.
     */
    public record BugSummary(String id, String key, String projectId, String title, String status, String severity,
            String priority, String assigneeId, String reporterId, Instant createdAt, Instant updatedAt,
            Long version) {

        static BugSummary from(Task task, BugDetails details) {
            return new BugSummary(task.getId(), task.getKey(), task.getProjectId(), task.getTitle(),
                    details.getStatus(), details.getSeverity(), task.getPriority(), task.getAssigneeId(),
                    task.getReporterId(), task.getCreatedAt(), task.getUpdatedAt(), task.getVersion());
        }
    }

    /** Bugs per summary card, in the whole scope (the project or all projects), whatever the filters. */
    public record BugCounts(long total, long open, long inProgress, long resolved) {
    }

    public record BugPage(List<BugSummary> items, int page, int size, long totalItems, int totalPages,
            BugCounts counts) {
    }

    /** The task a bug mentions as related (e.g. the story it breaks). */
    public record RelatedTask(String id, String key, String title, String type, String status) {

        static RelatedTask from(Task task) {
            return new RelatedTask(task.getId(), task.getKey(), task.getTitle(), task.getType(), task.getStatus());
        }
    }

    public record AttachmentResponse(String id, String name, String url, String contentType, long size,
            String uploadedById, Instant createdAt) {
    }

    /**
     * The bug page. availableActions are the workflow steps the signed-in user can take now;
     * canEdit says whether they can change the details and add files. version is its task's: it goes
     * up with every saved change (details, workflow step, attachments) and is sent back as If-Match.
     */
    public record BugResponse(String id, String key, String projectId, String title, String description,
            String status, String boardStatus, String severity, String priority, String stepsToReproduce,
            String expectedResult, String actualResult, String environment, String browserDevice,
            String assigneeId, String reporterId, String qaTesterId, RelatedTask relatedTask, int reopenCount,
            Instant statusChangedAt, Instant closedAt, Instant createdAt, Instant updatedAt,
            List<AttachmentResponse> attachments, List<String> availableActions, boolean canEdit, Long version) {
    }

    /** A line of the bug's history; actorId is null when nobody is known. */
    public record BugEventResponse(String id, String actorId, String type, String fromStatus, String toStatus,
            String summary, String note, Instant createdAt) {

        static BugEventResponse from(BugEvent event) {
            return new BugEventResponse(event.getId(), event.getActorId(), event.getType(), event.getFromStatus(),
                    event.getToStatus(), event.getSummary(), event.getNote(), event.getCreatedAt());
        }
    }
}
