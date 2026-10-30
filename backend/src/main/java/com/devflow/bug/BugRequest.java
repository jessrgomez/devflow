package com.devflow.bug;

/**
 * The bug form (create). There is no reporter or key field on purpose: the reporter
 * is always the signed-in user and the key is the project's next task number.
 */
public record BugRequest(String title, String description, String stepsToReproduce, String expectedResult,
        String actualResult, String severity, String priority, String environment, String browserDevice,
        String assigneeId, String relatedTaskId) {
}
