package com.devflow.auth;

import static com.devflow.auth.ProjectPermission.ASSIGN_BUGS;
import static com.devflow.auth.ProjectPermission.ASSIGN_TASKS;
import static com.devflow.auth.ProjectPermission.CHAT;
import static com.devflow.auth.ProjectPermission.CLOSE_BUGS;
import static com.devflow.auth.ProjectPermission.CREATE_BUGS;
import static com.devflow.auth.ProjectPermission.CREATE_TASKS;
import static com.devflow.auth.ProjectPermission.CREATE_TESTS;
import static com.devflow.auth.ProjectPermission.DEPLOY;
import static com.devflow.auth.ProjectPermission.MANAGE_CHANNELS;
import static com.devflow.auth.ProjectPermission.MANAGE_MEETINGS;
import static com.devflow.auth.ProjectPermission.MANAGE_MEMBERS;
import static com.devflow.auth.ProjectPermission.MANAGE_PROJECT_SETTINGS;
import static com.devflow.auth.ProjectPermission.MANAGE_RELEASES;
import static com.devflow.auth.ProjectPermission.PARTICIPATE_MEETINGS;
import static com.devflow.auth.ProjectPermission.REOPEN_BUGS;
import static com.devflow.auth.ProjectPermission.REVIEW_TASKS;
import static com.devflow.auth.ProjectPermission.RUN_QA;
import static com.devflow.auth.ProjectPermission.START_CALLS;
import static com.devflow.auth.ProjectPermission.TRIAGE_BUGS;
import static com.devflow.auth.ProjectPermission.UPDATE_BUGS;
import static com.devflow.auth.ProjectPermission.UPDATE_PROJECT;
import static com.devflow.auth.ProjectPermission.UPDATE_TASKS;
import static com.devflow.auth.ProjectPermission.VERIFY_BUGS;
import static com.devflow.auth.ProjectPermission.VERIFY_TASKS;
import static com.devflow.auth.ProjectPermission.VIEW;
import static com.devflow.auth.ProjectPermission.VIEW_BUGS;
import static com.devflow.auth.ProjectPermission.VIEW_CHAT;
import static com.devflow.auth.ProjectPermission.VIEW_MEETINGS;
import static com.devflow.auth.ProjectPermission.VIEW_QA;
import static com.devflow.auth.ProjectPermission.VIEW_RELEASES;

import com.devflow.project.ProjectRole;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The role permission matrix: what each role gives, as admins configure it (Team & roles,
 * Permissions; stored in role_permissions, see RoleGrantsStore). Three parts:
 *
 *   workspace     the workspace permissions of each workspace role (projects.create, users.manage...)
 *   inProjects    the project permissions each workspace role gives in the projects its holder sees
 *                 (projects.view, tasks.create...; admins: the leads' permissions everywhere)
 *   projectRoles  what each project role adds there, and "no project role" (a member without one)
 *
 * A project role only adds to the workspace role's permissions where the person works (their
 * workspace role has projects.work_in_own or projects.work_in_any); elsewhere (a viewer, by default)
 * they keep the view keys only. Restrictions on a membership then take permissions away.
 *
 * {@link #defaults()} is the matrix DevFlow shipped with (the V11, V15 and V18 migrations store the same
 * rows, checked by PermissionMatrixIT); behaviour is unchanged until an admin edits it.
 *
 * Guardrails ({@link #lockedViolations()}): the admin role always keeps the permissions to manage
 * people and permissions (nobody locks everyone out), and only the admin role can have
 * permissions.view or permissions.manage (nobody else can grant themselves more).
 */
public record RoleGrants(Map<Role, Set<Permission>> workspace, Map<Role, Set<ProjectPermission>> inProjects,
        Map<ProjectRole, Set<ProjectPermission>> projectRoles, Set<ProjectPermission> noProjectRole) {

    /** Stored as the role of "no project role" rows (role_permissions.role). */
    public static final String NO_PROJECT_ROLE = "none";

    /** What the admin role always has. */
    public static final Set<Permission> ADMIN_ALWAYS = Collections.unmodifiableSet(EnumSet.of(
            Permission.VIEW_USERS, Permission.MANAGE_USERS, Permission.VIEW_PERMISSIONS, Permission.MANAGE_PERMISSIONS));

    /** What only the admin role can have. */
    public static final Set<Permission> ADMIN_ONLY = Collections.unmodifiableSet(EnumSet.of(
            Permission.VIEW_PERMISSIONS, Permission.MANAGE_PERMISSIONS));

    public RoleGrants {
        workspace = freeze(workspace, Role.class, Permission.class);
        inProjects = freeze(inProjects, Role.class, ProjectPermission.class);
        projectRoles = freeze(projectRoles, ProjectRole.class, ProjectPermission.class);
        noProjectRole = noProjectRole == null || noProjectRole.isEmpty()
                ? Collections.unmodifiableSet(EnumSet.noneOf(ProjectPermission.class))
                : Collections.unmodifiableSet(EnumSet.copyOf(noProjectRole));
    }

    public Set<Permission> workspace(Role role) {
        return workspace.get(role);
    }

    public boolean has(Role role, Permission permission) {
        return workspace.get(role).contains(permission);
    }

    /** The workspace permission values of a role, sorted (sent with the session). */
    public List<String> workspaceValues(Role role) {
        return workspace.get(role).stream().map(Permission::value).sorted().toList();
    }

    public Set<ProjectPermission> inProjects(Role role) {
        return inProjects.get(role);
    }

    /** What a project role adds; null: what a member without a project role gets. */
    public Set<ProjectPermission> projectRole(ProjectRole projectRole) {
        return projectRole == null ? noProjectRole : projectRoles.get(projectRole);
    }

    /** The guardrails this matrix breaks, as messages (empty: fine). */
    public List<String> lockedViolations() {
        List<String> violations = new ArrayList<>();
        Set<Permission> admin = workspace.get(Role.ADMIN);
        for (Permission permission : ADMIN_ALWAYS) {
            if (!admin.contains(permission)) {
                violations.add("The admin role always keeps “" + permission.value()
                        + "”, so nobody locks everyone out of people and permissions.");
            }
        }
        for (Role role : Role.values()) {
            if (role == Role.ADMIN) {
                continue;
            }
            for (Permission permission : ADMIN_ONLY) {
                if (workspace.get(role).contains(permission)) {
                    violations.add("Only the admin role can have “" + permission.value() + "”.");
                }
            }
        }
        return violations;
    }

    // ---------- The defaults (the rules DevFlow had before permissions were configurable) ----------

    private static final Set<ProjectPermission> VIEWS = EnumSet.of(VIEW, VIEW_BUGS, VIEW_QA, VIEW_CHAT, VIEW_RELEASES,
            VIEW_MEETINGS);
    /** Every role, viewers too (V15): starting a call on the project's call link. */
    private static final Set<ProjectPermission> CALLS = EnumSet.of(START_CALLS);
    private static final Set<ProjectPermission> WORK = EnumSet.of(CREATE_TASKS, UPDATE_TASKS, CREATE_BUGS, UPDATE_BUGS,
            REOPEN_BUGS, CHAT, MANAGE_CHANNELS, MANAGE_MEETINGS, PARTICIPATE_MEETINGS);
    /** Admins (every project) and managers (theirs): the leads' permissions, approvals excepted. */
    private static final Set<ProjectPermission> RUN_PROJECT = EnumSet.of(ASSIGN_TASKS, ASSIGN_BUGS, TRIAGE_BUGS,
            CLOSE_BUGS, CREATE_TESTS, RUN_QA, MANAGE_RELEASES, DEPLOY, UPDATE_PROJECT, MANAGE_PROJECT_SETTINGS,
            MANAGE_MEMBERS);
    private static final Set<ProjectPermission> LEAD = EnumSet.of(ASSIGN_TASKS, ASSIGN_BUGS, TRIAGE_BUGS, CLOSE_BUGS);
    private static final Set<ProjectPermission> TESTER = EnumSet.of(VERIFY_BUGS, VERIFY_TASKS, CREATE_TESTS, RUN_QA);

    public static RoleGrants defaults() {
        Map<Role, Set<Permission>> workspace = new EnumMap<>(Role.class);
        workspace.put(Role.ADMIN, EnumSet.allOf(Permission.class));
        workspace.put(Role.MANAGER, EnumSet.of(Permission.CREATE_PROJECTS, Permission.MANAGE_PROJECTS,
                Permission.WORK_IN_OWN_PROJECTS));
        workspace.put(Role.MEMBER, EnumSet.of(Permission.WORK_IN_OWN_PROJECTS));
        workspace.put(Role.VIEWER, EnumSet.noneOf(Permission.class));

        Map<Role, Set<ProjectPermission>> inProjects = new EnumMap<>(Role.class);
        inProjects.put(Role.ADMIN, union(VIEWS, CALLS, WORK, RUN_PROJECT));
        inProjects.put(Role.MANAGER, union(VIEWS, CALLS, WORK, RUN_PROJECT));
        inProjects.put(Role.MEMBER, union(VIEWS, CALLS, WORK));
        inProjects.put(Role.VIEWER, union(VIEWS, CALLS));

        Map<ProjectRole, Set<ProjectPermission>> projectRoles = new EnumMap<>(ProjectRole.class);
        projectRoles.put(ProjectRole.PROJECT_MANAGER, union(LEAD, EnumSet.of(MANAGE_RELEASES, MANAGE_PROJECT_SETTINGS,
                MANAGE_MEMBERS)));
        projectRoles.put(ProjectRole.TEAM_LEAD, union(LEAD, TESTER, EnumSet.of(REVIEW_TASKS, MANAGE_MEMBERS)));
        projectRoles.put(ProjectRole.TECH_LEAD, union(LEAD, TESTER, EnumSet.of(REVIEW_TASKS, MANAGE_RELEASES, DEPLOY)));
        projectRoles.put(ProjectRole.FRONTEND_DEVELOPER, EnumSet.noneOf(ProjectPermission.class));
        projectRoles.put(ProjectRole.BACKEND_DEVELOPER, EnumSet.noneOf(ProjectPermission.class));
        projectRoles.put(ProjectRole.UI_UX_DESIGNER, EnumSet.noneOf(ProjectPermission.class));
        projectRoles.put(ProjectRole.QA_ENGINEER, union(TESTER));
        return new RoleGrants(workspace, inProjects, projectRoles, EnumSet.of(CREATE_TESTS, RUN_QA));
    }

    @SafeVarargs
    private static Set<ProjectPermission> union(Set<ProjectPermission>... sets) {
        EnumSet<ProjectPermission> all = EnumSet.noneOf(ProjectPermission.class);
        for (Set<ProjectPermission> set : sets) {
            all.addAll(set);
        }
        return all;
    }

    /** Every key of {@code keyType} present (missing ones empty), values copied and read-only. */
    private static <K extends Enum<K>, V extends Enum<V>> Map<K, Set<V>> freeze(Map<K, Set<V>> source, Class<K> keyType,
            Class<V> valueType) {
        Map<K, Set<V>> copy = new EnumMap<>(keyType);
        for (K key : keyType.getEnumConstants()) {
            Set<V> values = source == null ? null : source.get(key);
            copy.put(key, Collections.unmodifiableSet(values == null || values.isEmpty() ? EnumSet.noneOf(valueType)
                    : EnumSet.copyOf(values)));
        }
        return Collections.unmodifiableMap(copy);
    }
}
