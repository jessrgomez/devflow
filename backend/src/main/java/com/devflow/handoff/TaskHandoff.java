package com.devflow.handoff;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * What the developer tells QA about a story or task before it is tested (one per task; writing
 * it again replaces it). See HandoffService.
 */
@Entity
@Table(name = "task_handoffs")
public class TaskHandoff {

    @Id
    @Column(name = "task_id")
    private String taskId;

    @Column(name = "project_id")
    private String projectId;

    @Column(name = "what_changed")
    private String whatChanged;

    @Column(name = "how_to_test")
    private String howToTest;

    /** development | staging | uat, or null. */
    private String environment;

    private String notes;

    @Column(name = "written_by_id")
    private String writtenById;

    @Column(name = "written_at")
    private Instant writtenAt;

    protected TaskHandoff() {
    }

    TaskHandoff(String taskId, String projectId) {
        this.taskId = taskId;
        this.projectId = projectId;
    }

    void write(HandoffValidator.Values values, String userId, Instant now) {
        this.whatChanged = values.whatChanged();
        this.howToTest = values.howToTest();
        this.environment = values.environment();
        this.notes = values.notes();
        this.writtenById = userId;
        this.writtenAt = now;
    }

    public String getTaskId() {
        return taskId;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getWhatChanged() {
        return whatChanged;
    }

    public String getHowToTest() {
        return howToTest;
    }

    public String getEnvironment() {
        return environment;
    }

    public String getNotes() {
        return notes;
    }

    public String getWrittenById() {
        return writtenById;
    }

    public Instant getWrittenAt() {
        return writtenAt;
    }
}
