package com.devflow.auth;

import java.util.Arrays;
import java.util.Optional;

/**
 * Workspace roles, stored in users.role as the lowercase value. By default:
 *
 *   admin    sees and runs every project, and manages people, roles and permissions
 *   manager  creates projects, and runs the projects they're members of (only those)
 *   member   works in the projects they're a member of
 *   viewer   read-only, in the projects they're a member of
 *
 * What each role may do is configurable by admins (Team & roles, Permissions): see
 * {@link RoleGrants}, which also holds these defaults. What someone may do inside a project also
 * depends on their project role there and any restrictions on their membership: see
 * {@link ProjectPermissions}.
 */
public enum Role {

    ADMIN("admin"),
    MANAGER("manager"),
    MEMBER("member"),
    VIEWER("viewer");

    private final String value;

    Role(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static Optional<Role> fromValue(String value) {
        return Arrays.stream(values()).filter(role -> role.value.equals(value)).findFirst();
    }
}
