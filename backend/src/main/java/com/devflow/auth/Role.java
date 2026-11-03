package com.devflow.auth;

import static com.devflow.auth.Permission.CREATE_PROJECTS;
import static com.devflow.auth.Permission.DEACTIVATE_USERS;
import static com.devflow.auth.Permission.MANAGE_ALL_PROJECTS;
import static com.devflow.auth.Permission.MANAGE_USERS;
import static com.devflow.auth.Permission.REMOVE_USERS;
import static com.devflow.auth.Permission.RESTORE_USERS;
import static com.devflow.auth.Permission.VIEW_USERS;
import static com.devflow.auth.Permission.WORK_IN_ANY_PROJECT;
import static com.devflow.auth.Permission.WORK_IN_OWN_PROJECTS;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Workspace roles, stored in users.role as the lowercase value.
 *
 *   admin    everything a manager can do, plus managing people and their workspace roles
 *   manager  creates and edits projects and their members; works in every project
 *   member   works in the projects they're a member of
 *   viewer   read-only, in the projects they're a member of
 *
 * What someone may do inside a project also depends on their project role there and any
 * restrictions on their membership: see {@link ProjectPermissions}.
 */
public enum Role {

    ADMIN("admin", EnumSet.of(CREATE_PROJECTS, MANAGE_ALL_PROJECTS, WORK_IN_ANY_PROJECT, WORK_IN_OWN_PROJECTS,
            VIEW_USERS, MANAGE_USERS, DEACTIVATE_USERS, REMOVE_USERS, RESTORE_USERS)),
    MANAGER("manager", EnumSet.of(CREATE_PROJECTS, MANAGE_ALL_PROJECTS, WORK_IN_ANY_PROJECT, WORK_IN_OWN_PROJECTS)),
    MEMBER("member", EnumSet.of(WORK_IN_OWN_PROJECTS)),
    VIEWER("viewer", EnumSet.noneOf(Permission.class));

    private final String value;
    private final Set<Permission> permissions;

    Role(String value, Set<Permission> permissions) {
        this.value = value;
        this.permissions = permissions;
    }

    public String value() {
        return value;
    }

    public boolean has(Permission permission) {
        return permissions.contains(permission);
    }

    /** The permission strings sent to the frontend, in a stable order. */
    public List<String> permissionValues() {
        return permissions.stream().map(Permission::value).sorted().toList();
    }

    public static Optional<Role> fromValue(String value) {
        return Arrays.stream(values()).filter(role -> role.value.equals(value)).findFirst();
    }
}
