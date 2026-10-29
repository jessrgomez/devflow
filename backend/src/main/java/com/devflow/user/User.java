package com.devflow.user;

import com.devflow.auth.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Someone in the workspace, with their account: role, active flag and password hash. */
@Entity
@Table(name = "users")
public class User {

    @Id
    private String id;

    private String name;

    private String initials;

    private String email;

    private String title;

    @Column(name = "avatar_color")
    private String avatarColor;

    /** admin | manager | member | viewer (see {@link Role}). */
    private String role;

    /** Deactivated people can't sign in, but stay on the tasks and messages they're part of. */
    private boolean active;

    /** Salted BCrypt hash ("{bcrypt}$2a$10$..."), or null if this person can't sign in. Never sent to clients. */
    @Column(name = "password_hash")
    private String passwordHash;

    /** Sessions that signed in before this moment are signed out. */
    @Column(name = "password_changed_at")
    private Instant passwordChangedAt;

    protected User() {
    }

    public User(String id, String name, String initials, String email, String title, String avatarColor, Role role) {
        this.id = id;
        this.name = name;
        this.initials = initials;
        this.email = email;
        this.title = title;
        this.avatarColor = avatarColor;
        this.role = role.value();
        this.active = true;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getInitials() {
        return initials;
    }

    public String getEmail() {
        return email;
    }

    public String getTitle() {
        return title;
    }

    public String getAvatarColor() {
        return avatarColor;
    }

    /** Unknown values (only possible through manual database edits) count as the safest role, viewer. */
    public Role getRole() {
        return Role.fromValue(role).orElse(Role.VIEWER);
    }

    public void setRole(Role role) {
        this.role = role.value();
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public Instant getPasswordChangedAt() {
        return passwordChangedAt;
    }

    public void setPassword(String passwordHash, Instant changedAt) {
        this.passwordHash = passwordHash;
        this.passwordChangedAt = changedAt;
    }
}
