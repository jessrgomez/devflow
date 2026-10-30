package com.devflow.bug;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * What a bug has beyond its task (bug_details): the workflow status, severity and
 * how to reproduce it. The task row holds the key, title, description, priority,
 * assignee and reporter.
 */
@Entity
@Table(name = "bug_details")
public class BugDetails {

    @Id
    @Column(name = "task_id")
    private String taskId;

    private String status;

    private String severity;

    @Column(name = "steps_to_reproduce")
    private String stepsToReproduce;

    @Column(name = "expected_result")
    private String expectedResult;

    @Column(name = "actual_result")
    private String actualResult;

    /** One of BugMeta.ENVIRONMENTS, or null when not known. */
    private String environment;

    @Column(name = "browser_device")
    private String browserDevice;

    @Column(name = "related_task_id")
    private String relatedTaskId;

    /** Who took the fix into QA testing (they can't be its assignee). Cleared when the bug goes back. */
    @Column(name = "qa_tester_id")
    private String qaTesterId;

    @Column(name = "reopen_count")
    private int reopenCount;

    @Column(name = "status_changed_at")
    private Instant statusChangedAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    protected BugDetails() {
    }

    /** A new bug: open, with nothing known yet but its severity. */
    BugDetails(String taskId, String severity, Instant now) {
        this.taskId = taskId;
        this.status = BugMeta.OPEN;
        this.severity = severity;
        this.stepsToReproduce = "";
        this.expectedResult = "";
        this.actualResult = "";
        this.browserDevice = "";
        this.statusChangedAt = now;
    }

    void apply(BugValidator.Values values) {
        severity = values.severity();
        stepsToReproduce = values.stepsToReproduce();
        expectedResult = values.expectedResult();
        actualResult = values.actualResult();
        environment = values.environment();
        browserDevice = values.browserDevice();
        relatedTaskId = values.relatedTaskId();
    }

    /** A bug handed over from a failed test: the test's steps and what happened. */
    void describe(String steps, String expected, String actual) {
        stepsToReproduce = steps;
        expectedResult = expected;
        actualResult = actual;
    }

    /** Moves the bug along the workflow (BugWorkflow has already allowed it). */
    void moveTo(String newStatus, String actorId, Instant now) {
        switch (newStatus) {
            case BugMeta.QA_TESTING -> qaTesterId = actorId;
            case BugMeta.IN_PROGRESS, BugMeta.OPEN -> qaTesterId = null;
            default -> {
                // the tester stays on record once the fix is verified or closed
            }
        }
        if (BugMeta.OPEN.equals(newStatus) && !BugMeta.OPEN.equals(status)) {
            reopenCount++;
        }
        closedAt = BugMeta.CLOSED.equals(newStatus) ? now : null;
        status = newStatus;
        statusChangedAt = now;
    }

    public String getTaskId() {
        return taskId;
    }

    public String getStatus() {
        return status;
    }

    public String getSeverity() {
        return severity;
    }

    public String getStepsToReproduce() {
        return stepsToReproduce;
    }

    public String getExpectedResult() {
        return expectedResult;
    }

    public String getActualResult() {
        return actualResult;
    }

    public String getEnvironment() {
        return environment;
    }

    public String getBrowserDevice() {
        return browserDevice;
    }

    public String getRelatedTaskId() {
        return relatedTaskId;
    }

    public String getQaTesterId() {
        return qaTesterId;
    }

    public int getReopenCount() {
        return reopenCount;
    }

    public Instant getStatusChangedAt() {
        return statusChangedAt;
    }

    public Instant getClosedAt() {
        return closedAt;
    }
}
