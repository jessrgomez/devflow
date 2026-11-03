package com.devflow.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** The workspace-wide settings: one row, id 1 (workspace_settings). */
@Entity
@Table(name = "workspace_settings")
public class WorkspaceSettings {

    public static final int ID = 1;

    @Id
    private Integer id;

    @Column(name = "workspace_name")
    private String workspaceName;

    @Column(name = "session_timeout_minutes")
    private int sessionTimeoutMinutes;

    @Column(name = "updated_at")
    private Instant updatedAt;

    protected WorkspaceSettings() {
    }

    public String getWorkspaceName() {
        return workspaceName;
    }

    public int getSessionTimeoutMinutes() {
        return sessionTimeoutMinutes;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void set(String workspaceName, int sessionTimeoutMinutes, Instant now) {
        this.workspaceName = workspaceName;
        this.sessionTimeoutMinutes = sessionTimeoutMinutes;
        this.updatedAt = now;
    }
}
