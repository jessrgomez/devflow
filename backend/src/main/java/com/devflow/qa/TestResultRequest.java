package com.devflow.qa;

import java.util.List;

/**
 * The fields of POST /api/test-cases/{testCaseId}/results (the "result" part of
 * the multipart request; files come as "files" parts). From qaService.recordTestResult:
 *   status    'passed' | 'failed' | 'blocked'
 *   handoff   failed only: null | { type: 'create', title, priority, assigneeId } | { type: 'link', taskId, reopen }
 *   closeBug  passed retest only: move the bug from the failed run to Done
 *   expectedTestCaseUpdatedAt  optional: the test case's updatedAt as the client last saw it (ISO
 *             instant); when the case has been changed since, 409 version_conflict
 */
public record TestResultRequest(String status, String notes, List<Link> links, Handoff handoff, Boolean closeBug,
        String expectedTestCaseUpdatedAt) {

    public record Link(String url, String name) {
    }

    public record Handoff(String type, String title, String priority, String assigneeId, String taskId,
            Boolean reopen) {
    }
}
