package com.devflow.qa;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** A test case. Its current state isn't stored here: it is its newest result. */
@Entity
@Table(name = "test_cases")
public class TestCase {

    @Id
    private String id;

    @Column(name = "project_id")
    private String projectId;

    /** 311 in TC-311. */
    @Column(name = "case_number")
    private int number;

    @Column(name = "case_key")
    private String key;

    private String suite;

    private String title;

    private String priority;

    /** The task or story this case tests. */
    @Column(name = "task_id")
    private String taskId;

    private String preconditions;

    @ElementCollection
    @CollectionTable(name = "test_case_steps", joinColumns = @JoinColumn(name = "test_case_id"))
    @OrderColumn(name = "position")
    private List<TestStep> steps = new ArrayList<>();

    @Column(name = "created_by_id")
    private String createdById;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    protected TestCase() {
    }

    TestCase(String id, String projectId, int number, String createdById, Instant createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.number = number;
        this.key = "TC-" + number;
        this.createdById = createdById;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    /** Copies the editable fields (the same ones as the test case form). */
    void apply(TestCaseValidator.Values values, Instant now) {
        title = values.title();
        suite = values.suite();
        priority = values.priority();
        taskId = values.taskId();
        preconditions = values.preconditions();
        steps = new ArrayList<>(values.steps());
        updatedAt = now;
    }

    public String getId() {
        return id;
    }

    public String getProjectId() {
        return projectId;
    }

    public int getNumber() {
        return number;
    }

    public String getKey() {
        return key;
    }

    public String getSuite() {
        return suite;
    }

    public String getTitle() {
        return title;
    }

    public String getPriority() {
        return priority;
    }

    public String getTaskId() {
        return taskId;
    }

    public String getPreconditions() {
        return preconditions;
    }

    public List<TestStep> getSteps() {
        return List.copyOf(steps);
    }

    public String getCreatedById() {
        return createdById;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
