package com.devflow.qa;

import java.util.List;

/** POST /api/projects/{projectId}/test-cases body (testCaseValidation.toTestCasePayload). */
public record TestCaseRequest(String title, String suite, String priority, String taskId, String preconditions,
        List<Step> steps) {

    public record Step(String action, String expected) {
    }
}
