package com.devflow.qa;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * One run of a test case. bugTaskId is the bug handed to developers (failed)
 * or the fix a retest confirmed (passed); retestOfResultId is set when this run
 * re-checks an earlier failure. Evidence rows point here by result_id.
 */
@Entity
@Table(name = "test_results")
public class TestResult {

    @Id
    private String id;

    @Column(name = "test_case_id")
    private String testCaseId;

    @Column(name = "project_id")
    private String projectId;

    private String status;

    private String notes;

    @Column(name = "bug_task_id")
    private String bugTaskId;

    @Column(name = "retest_of_result_id")
    private String retestOfResultId;

    @Column(name = "executed_by_id")
    private String executedById;

    @Column(name = "executed_at")
    private Instant executedAt;

    protected TestResult() {
    }

    TestResult(String id, TestCase testCase, String status, String notes, String bugTaskId, String retestOfResultId,
            String executedById, Instant executedAt) {
        this.id = id;
        this.testCaseId = testCase.getId();
        this.projectId = testCase.getProjectId();
        this.status = status;
        this.notes = notes;
        this.bugTaskId = bugTaskId;
        this.retestOfResultId = retestOfResultId;
        this.executedById = executedById;
        this.executedAt = executedAt;
    }

    public String getId() {
        return id;
    }

    public String getTestCaseId() {
        return testCaseId;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getStatus() {
        return status;
    }

    public String getNotes() {
        return notes;
    }

    public String getBugTaskId() {
        return bugTaskId;
    }

    public String getRetestOfResultId() {
        return retestOfResultId;
    }

    public String getExecutedById() {
        return executedById;
    }

    public Instant getExecutedAt() {
        return executedAt;
    }
}
