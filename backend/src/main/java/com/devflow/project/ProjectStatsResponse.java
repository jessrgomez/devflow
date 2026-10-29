package com.devflow.project;

/** Task counts for one project on the Projects page (projectService.fetchProjectStats). */
public record ProjectStatsResponse(String projectId, long totalCount, long openCount, long doneCount,
        long openBugCount) {
}
