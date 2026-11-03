package com.devflow.user;

import com.devflow.auth.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Someone in the workspace, with their account: role, active flag and password hash.
 *
 * Lifecycle: active -> deactivated (can't sign in) -> removed (soft-deleted, hidden from team
 * lists, restorable). Removal is allowed 30 days after deactivation (AccountLifecycle). The row
 * is never deleted, so the tasks, messages and history that refer to this person keep their name.
 */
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

    /** When the account was last deactivated; null while active. Reactivating restarts the 30 days. */
    @Column(name = "deactivated_at")
    private Instant deactivatedAt;

    /** When an admin removed the account (soft deletion); null otherwise. */
    @Column(name = "deleted_at")
    private Instant deletedAt;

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

    /** Settings > Profile: what someone may change about themselves. */
    public void setProfile(String name, String initials, String title, String avatarColor) {
        this.name = name;
        this.initials = initials;
        this.title = title;
        this.avatarColor = avatarColor;
    }

    public void setRole(Role role) {
        this.role = role.value();
    }

    public boolean isActive() {
        return active;
    }

    /** Activates or deactivates, recording when it was deactivated. Setting the same state changes nothing. */
    public void setActive(boolean active, Instant now) {
        if (active == this.active) {
            return;
        }
        this.active = active;
        this.deactivatedAt = active ? null : now;
    }

    public Instant getDeactivatedAt() {
        return deactivatedAt;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public boolean isRemoved() {
        return deletedAt != null;
    }

    /** Soft removal (AccountService checks who may do it, and when). */
    public void markRemoved(Instant now) {
        deletedAt = now;
    }

    /** Back from the Removed tab, still deactivated (with its original deactivation date). */
    public void restore() {
        deletedAt = null;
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
