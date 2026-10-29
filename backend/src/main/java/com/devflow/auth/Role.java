package com.devflow.auth;

import static com.devflow.auth.Permission.MANAGE_PROJECTS;
import static com.devflow.auth.Permission.MANAGE_USERS;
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
 *   admin    everything, including managing people and roles
 *   manager  creates and edits projects; works in every project
 *   member   works in the projects they're a member of
 *   viewer   read-only
 */
public enum Role {

    ADMIN("admin", EnumSet.of(MANAGE_USERS, MANAGE_PROJECTS, WORK_IN_ANY_PROJECT, WORK_IN_OWN_PROJECTS)),
    MANAGER("manager", EnumSet.of(MANAGE_PROJECTS, WORK_IN_ANY_PROJECT, WORK_IN_OWN_PROJECTS)),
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
