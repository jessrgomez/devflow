package com.devflow.qa;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

public record TestResultResponse(String id, String testCaseId, String projectId, String status, String notes,
        List<EvidenceResponse> evidence, String bugTaskId, String retestOfResultId, String executedById,
        Instant executedAt) {

    /** { id, type: 'file' | 'link', name, url, contentType?, size? }; a file's url downloads it. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record EvidenceResponse(String id, String type, String name, String url, String contentType, Long size) {
    }

    /** The result without which bug it was handed to (for someone who can't see Issues & Bugs). */
    TestResultResponse withoutBug() {
        return bugTaskId == null ? this : new TestResultResponse(id, testCaseId, projectId, status, notes, evidence,
                null, retestOfResultId, executedById, executedAt);
    }

    static TestResultResponse from(TestResult result, List<EvidenceResponse> evidence) {
        return new TestResultResponse(result.getId(), result.getTestCaseId(), result.getProjectId(),
                result.getStatus(), result.getNotes(), evidence, result.getBugTaskId(), result.getRetestOfResultId(),
                result.getExecutedById(), result.getExecutedAt());
    }
}
