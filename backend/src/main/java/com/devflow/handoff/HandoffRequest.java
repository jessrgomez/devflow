package com.devflow.handoff;

/** PUT /api/tasks/{taskId}/handoff. environment: development | staging | uat, or null. */
public record HandoffRequest(String whatChanged, String howToTest, String environment, String notes) {
}
