package com.devflow.auth;

/**
 * What someone may do. Roles are bundles of these (see {@link Role}); the
 * frontend receives the same strings to decide which buttons to offer.
 */
public enum Permission {

    /** Create projects and change any project's name, color and members. */
    MANAGE_PROJECTS("projects:manage"),

    /** Create and change tasks, test cases, results and chat in every project. */
    WORK_IN_ANY_PROJECT("work:any-project"),

    /** The same, but only in projects the person is a member of. */
    WORK_IN_OWN_PROJECTS("work:own-projects"),

    /** Create accounts, change roles, deactivate people, reset passwords. */
    MANAGE_USERS("users:manage");

    private final String value;

    Permission(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }
}
