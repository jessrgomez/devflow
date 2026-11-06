package com.devflow.auth;

import com.devflow.project.ProjectRole;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Reads and saves the role permission matrix (table role_permissions, one row per role and
 * permission it gives):
 *
 *   scope 'workspace'     role admin|manager|member|viewer, a workspace permission (users.manage...)
 *   scope 'project'       role admin|manager|member|viewer, a project permission it gives in projects
 *   scope 'project_role'  role a project role, or 'none' (no project role), a project permission
 *
 * Read once per request (so a change applies from the next request, on every server thread) and on
 * demand outside requests (live updates). Rows with an unknown role or permission are ignored.
 */
@Component
public class RoleGrantsStore {

    static final String WORKSPACE = "workspace";
    static final String PROJECT = "project";
    static final String PROJECT_ROLE = "project_role";

    private static final String REQUEST_ATTRIBUTE = RoleGrantsStore.class.getName() + ".grants";

    private final JdbcTemplate jdbc;

    public RoleGrantsStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The matrix in force for this request. */
    public RoleGrants current() {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request != null && request.getAttribute(REQUEST_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST)
                instanceof RoleGrants grants) {
            return grants;
        }
        RoleGrants grants = load();
        if (request != null) {
            request.setAttribute(REQUEST_ATTRIBUTE, grants, RequestAttributes.SCOPE_REQUEST);
        }
        return grants;
    }

    /** The matrix as stored. */
    public RoleGrants load() {
        return read("select scope, role, permission from role_permissions");
    }

    private RoleGrants read(String sql) {
        Map<Role, Set<Permission>> workspace = new EnumMap<>(Role.class);
        Map<Role, Set<ProjectPermission>> inProjects = new EnumMap<>(Role.class);
        Map<ProjectRole, Set<ProjectPermission>> projectRoles = new EnumMap<>(ProjectRole.class);
        Set<ProjectPermission> noProjectRole = EnumSet.noneOf(ProjectPermission.class);
        jdbc.query(sql, row -> {
            String scope = row.getString("scope");
            String role = row.getString("role");
            String permission = row.getString("permission");
            switch (scope) {
                case WORKSPACE -> Role.fromValue(role).ifPresent(r -> Permission.fromValue(permission)
                        .ifPresent(p -> workspace.computeIfAbsent(r, key -> EnumSet.noneOf(Permission.class)).add(p)));
                case PROJECT -> Role.fromValue(role).ifPresent(r -> ProjectPermission.fromValue(permission)
                        .ifPresent(p -> inProjects.computeIfAbsent(r, key -> EnumSet.noneOf(ProjectPermission.class))
                                .add(p)));
                case PROJECT_ROLE -> ProjectPermission.fromValue(permission).ifPresent(p -> {
                    if (RoleGrants.NO_PROJECT_ROLE.equals(role)) {
                        noProjectRole.add(p);
                    } else {
                        ProjectRole.fromValue(role).ifPresent(r -> projectRoles
                                .computeIfAbsent(r, key -> EnumSet.noneOf(ProjectPermission.class)).add(p));
                    }
                });
                default -> {
                    // another scope: not ours
                }
            }
        });
        return new RoleGrants(workspace, inProjects, projectRoles, noProjectRole);
    }

    /**
     * Locks the matrix for a change, in the caller's transaction (the workspace settings row): two
     * admins saving at once take turns. The matrix is then read with a locking read, which sees the
     * latest committed rows (the other admin's save), not the transaction's earlier snapshot: under
     * REPEATABLE READ a plain read would see the matrix as it was when this transaction first read it.
     */
    public RoleGrants lockAndLoad() {
        jdbc.queryForList("select id from workspace_settings where id = 1 for update");
        return read("select scope, role, permission from role_permissions for share");
    }

    /** Replaces the stored matrix (in the caller's transaction); later reads in this request see it. */
    public void save(RoleGrants grants) {
        jdbc.update("delete from role_permissions");
        List<Object[]> rows = new ArrayList<>();
        grants.workspace().forEach((role, permissions) -> permissions
                .forEach(p -> rows.add(new Object[] {WORKSPACE, role.value(), p.value()})));
        grants.inProjects().forEach((role, permissions) -> permissions
                .forEach(p -> rows.add(new Object[] {PROJECT, role.value(), p.value()})));
        grants.projectRoles().forEach((role, permissions) -> permissions
                .forEach(p -> rows.add(new Object[] {PROJECT_ROLE, role.value(), p.value()})));
        grants.noProjectRole().forEach(p -> rows.add(new Object[] {PROJECT_ROLE, RoleGrants.NO_PROJECT_ROLE, p.value()}));
        jdbc.batchUpdate("insert into role_permissions (scope, role, permission) values (?, ?, ?)", rows);
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request != null) {
            request.setAttribute(REQUEST_ATTRIBUTE, grants, RequestAttributes.SCOPE_REQUEST);
        }
    }
}
