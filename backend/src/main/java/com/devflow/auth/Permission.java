package com.devflow.auth;

/**
 * What someone may do in the workspace as a whole, from their workspace role (see {@link Role}).
 * What they may do inside one project is a {@link ProjectPermission}. The frontend receives the
 * same strings (GET /api/auth/session) to decide which buttons and pages to offer.
 *
 * Only features that exist have a key. Documented for later, not implemented:
 * settings.manage_system (workspace configuration and security).
 */
public enum Permission {

    /** Create projects. */
    CREATE_PROJECTS("projects.create"),

    /**
     * Change any project and its members (projects.update and projects.manage_members in every
     * project), including adding, changing or removing its Project Manager.
     */
    MANAGE_ALL_PROJECTS("projects.manage_all"),

    /** See and work in every project, member or not (still within the project permissions). */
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
    RESTORE_USERS("users.restore");

    private final String value;

    Permission(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }
}
