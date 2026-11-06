package com.devflow.auth;

import java.util.Arrays;
import java.util.Optional;

/**
 * What someone may do in the workspace as a whole, from their workspace role and the role
 * permissions admins configure (see {@link RoleGrants}). What they may do inside one project is a
 * {@link ProjectPermission}. The frontend receives the same strings (GET /api/auth/session) to
 * decide which buttons and pages to offer.
 *
 * Only features that exist have a key.
 */
public enum Permission {

    /** Create projects. */
    CREATE_PROJECTS("projects.create"),

    /**
     * Oversee project leadership: add, change or remove a project's Project Manager, and restrict a
     * Project Manager, a manager or an admin on a project. (What a role may do inside the projects
     * it sees, e.g. projects.update or projects.manage_members, is set in "In the projects they
     * see" of the role permission matrix, not by this permission.) Its holders' memberships are
     * also protected: only other holders restrict them.
     */
    MANAGE_PROJECTS("projects.manage"),

    /** See and work in every project, member or not (admins; still within the project permissions). */
    WORK_IN_ANY_PROJECT("projects.work_in_any"),

    /** See and work in the projects the person is a member of. */
    WORK_IN_OWN_PROJECTS("projects.work_in_own"),

    /** See every account on the Team & roles page, deactivated and removed ones too. */
    VIEW_USERS("users.view"),

    /** Add accounts, change workspace roles and reset passwords. */
    MANAGE_USERS("users.manage"),

    /** Deactivate and reactivate accounts. */
    DEACTIVATE_USERS("users.deactivate"),

    /** Remove accounts that have been deactivated long enough (soft delete). */
    REMOVE_USERS("users.remove"),

    /** Bring removed accounts back. */
    RESTORE_USERS("users.restore"),

    /** Change the workspace settings (name, session timeout) and see its security overview. */
    MANAGE_SYSTEM_SETTINGS("settings.manage_system"),

    /** See the role permission matrix (Team & roles, Permissions). */
    VIEW_PERMISSIONS("permissions.view"),

    /** Change the role permission matrix. Only the admin role can have it (see RoleGrants). */
    MANAGE_PERMISSIONS("permissions.manage");

    private final String value;

    Permission(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static Optional<Permission> fromValue(String value) {
        return Arrays.stream(values()).filter(permission -> permission.value.equals(value)).findFirst();
    }
}
