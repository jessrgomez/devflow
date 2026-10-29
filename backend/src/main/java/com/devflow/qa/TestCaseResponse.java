package com.devflow.qa;

import java.time.Instant;
import java.util.List;

public record TestCaseResponse(String id, String key, String projectId, String suite, String title, String priority,
        String taskId, String preconditions, List<TestStep> steps, String createdById, Instant createdAt,
        Instant updatedAt) {

    static TestCaseResponse from(TestCase testCase) {
        return new TestCaseResponse(testCase.getId(), testCase.getKey(), testCase.getProjectId(), testCase.getSuite(),
                testCase.getTitle(), testCase.getPriority(), testCase.getTaskId(), testCase.getPreconditions(),
                testCase.getSteps(), testCase.getCreatedById(), testCase.getCreatedAt(), testCase.getUpdatedAt());
    }
}
