package com.devflow.chat;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** A project channel, shown as #name. Every project member can read and post in it. */
@Entity
@Table(name = "channels")
public class Channel {

    @Id
    private String id;

    @Column(name = "project_id")
    private String projectId;

    /** Lowercase, unique in the project. */
    private String name;

    private String description;

    @Column(name = "created_by_id")
    private String createdById;

    @Column(name = "created_at")
    private Instant createdAt;

    protected Channel() {
    }

    Channel(String id, String projectId, String name, String description, String createdById, Instant createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.name = name;
        this.description = description;
        this.createdById = createdById;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getCreatedById() {
        return createdById;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
