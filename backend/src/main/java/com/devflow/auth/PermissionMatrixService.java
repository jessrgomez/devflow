package com.devflow.auth;

import com.devflow.audit.AuditService;
import com.devflow.common.ConflictException;
import com.devflow.common.CurrentUser;
import com.devflow.common.ErrorCodes;
import com.devflow.common.ForbiddenException;
import com.devflow.common.ValidationException;
import com.devflow.live.LiveUpdates;
import com.devflow.project.ProjectRole;
import com.devflow.project.ProjectService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The role permission matrix of Team & roles (GET/PUT /api/admin/permissions): what each workspace
 * role and project role gives. See RoleGrants for its parts and guardrails.
 *
 * Reading it takes permissions.view, or managing some project's members (the members dialog shows
 * what each project role gives). Changing it takes permissions.manage (only the admin role can have
 * it). A change applies to the next request of everyone, is in the audit log
 * (permissions.changed, with what was added and removed), and is announced live
 * ("permissions.changed") so every open page reloads the permissions it shows.
 */
@Service
public class PermissionMatrixService {

    private final RoleGrantsStore store;
    private final CurrentUser currentUser;
    private final ProjectService projects;
    private final AuditService audit;
    private final LiveUpdates live;

    public PermissionMatrixService(RoleGrantsStore store, CurrentUser currentUser, ProjectService projects,
            AuditService audit, LiveUpdates live) {
        this.store = store;
        this.currentUser = currentUser;
        this.projects = projects;
        this.audit = audit;
        this.live = live;
    }

    /**
     * The matrix as the API sends and receives it: permission values by role value, every role in
     * each part. version: the version the change was made from (from GET); when it's no longer the
     * stored one, another admin saved meanwhile and the change is refused (409) rather than undoing
     * theirs. Optional, for clients that don't send it.
     */
    public record Matrix(Map<String, List<String>> workspace, Map<String, List<String>> inProjects,
            Map<String, List<String>> projectRoles, String version) {
    }

    /** The matrix, its version, what can't change, and whether the signed-in user may change it. */
    public record MatrixResponse(Map<String, List<String>> workspace, Map<String, List<String>> inProjects,
            Map<String, List<String>> projectRoles, Map<String, List<String>> locked, List<String> adminOnly,
            boolean canManage, String version) {
    }

    /** Longest audit summary (audit_log.summary); a longer change is recorded in several entries. */
    static final int AUDIT_SUMMARY_MAX = 255;
    private static final String AUDIT_PREFIX = "Changed role permissions: ";

    @Transactional(readOnly = true)
    public MatrixResponse get() {
        boolean viewer = currentUser.can(Permission.VIEW_PERMISSIONS)
                || projects.myPermissionSets().values().stream()
                        .anyMatch(permissions -> permissions.contains(ProjectPermission.MANAGE_MEMBERS));
        if (!viewer) {
            throw new ForbiddenException("Only admins can see the role permissions.");
        }
        return response(store.current());
    }

    @Transactional
    public MatrixResponse update(Matrix body) {
        if (!currentUser.can(Permission.MANAGE_PERMISSIONS)) {
            throw new ForbiddenException("Only admins can change the role permissions.");
        }
        if (body == null || body.workspace() == null || body.inProjects() == null || body.projectRoles() == null) {
            throw ValidationException.of("permissions", "Send the whole matrix: workspace, inProjects and projectRoles.");
        }
        RoleGrants after = parse(body);
        RoleGrants before = store.lockAndLoad(); // after another admin's change that was saving meanwhile
        if (body.version() != null && !body.version().equals(version(before))) {
            throw new ConflictException("Another admin changed the role permissions while you were editing, so "
                    + "your changes weren't saved. Reload to see theirs, then make yours again.",
                    ErrorCodes.VERSION_CONFLICT, null);
        }
        List<String> violations = after.lockedViolations();
        if (!violations.isEmpty()) {
            throw ValidationException.of("permissions", violations.getFirst());
        }
        List<String> changes = describeChanges(before, after);
        if (changes.isEmpty()) {
            return response(before);
        }
        store.save(after);
        auditSummaries(changes).forEach(summary -> audit.workspaceEvent("permissions.changed", summary));
        live.permissionsChanged();
        return response(after);
    }

    // ---------- Reading the request ----------

    private static RoleGrants parse(Matrix body) {
        // Every role in every part: a role left out would otherwise lose everything it gives.
        for (Role role : Role.values()) {
            requirePresent(body.workspace(), role.value(), "workspace");
            requirePresent(body.inProjects(), role.value(), "inProjects");
        }
        for (ProjectRole role : ProjectRole.values()) {
            requirePresent(body.projectRoles(), role.value(), "projectRoles");
        }
        requirePresent(body.projectRoles(), RoleGrants.NO_PROJECT_ROLE, "projectRoles");
        Map<Role, Set<Permission>> workspace = new EnumMap<>(Role.class);
        body.workspace().forEach((role, values) -> workspace.put(role(role),
                values(values, Permission.class, Permission::fromValue, "workspace permission")));
        Map<Role, Set<ProjectPermission>> inProjects = new EnumMap<>(Role.class);
        body.inProjects().forEach((role, values) -> inProjects.put(role(role),
                values(values, ProjectPermission.class, ProjectPermission::fromValue, "project permission")));
        // Seeing a project comes with being able to see it (being on it, or every project): always kept.
        for (Role role : Role.values()) {
            inProjects.computeIfAbsent(role, key -> EnumSet.noneOf(ProjectPermission.class)).add(ProjectPermission.VIEW);
        }
        Map<ProjectRole, Set<ProjectPermission>> projectRoles = new EnumMap<>(ProjectRole.class);
        Set<ProjectPermission> noProjectRole = EnumSet.noneOf(ProjectPermission.class);
        body.projectRoles().forEach((role, values) -> {
            Set<ProjectPermission> permissions = values(values, ProjectPermission.class, ProjectPermission::fromValue,
                    "project permission");
            if (permissions.contains(ProjectPermission.VIEW)) {
                throw ValidationException.of("permissions", "Seeing the project comes with being on it: “"
                        + ProjectPermission.VIEW.value() + "” isn't a project role's to give.");
            }
            if (RoleGrants.NO_PROJECT_ROLE.equals(role)) {
                noProjectRole.addAll(permissions);
            } else {
                projectRoles.put(ProjectRole.fromValue(role).orElseThrow(
                        () -> ValidationException.of("permissions", "Unknown project role “" + role + "”.")), permissions);
            }
        });
        return new RoleGrants(workspace, inProjects, projectRoles, noProjectRole);
    }

    private static void requirePresent(Map<String, List<String>> part, String role, String name) {
        if (!part.containsKey(role)) {
            throw ValidationException.of("permissions",
                    "Send the whole matrix: role “" + role + "” is missing from " + name + ".");
        }
    }

    private static Role role(String value) {
        return Role.fromValue(value)
                .orElseThrow(() -> ValidationException.of("permissions", "Unknown workspace role “" + value + "”."));
    }

    private static <E extends Enum<E>> Set<E> values(Collection<String> values, Class<E> type,
            Function<String, java.util.Optional<E>> parse, String kind) {
        EnumSet<E> set = EnumSet.noneOf(type);
        if (values != null) {
            for (String value : values) {
                set.add(parse.apply(value)
                        .orElseThrow(() -> ValidationException.of("permissions", "Unknown " + kind + " “" + value + "”.")));
            }
        }
        return set;
    }

    // ---------- Answers ----------

    private MatrixResponse response(RoleGrants grants) {
        Map<String, List<String>> workspace = new LinkedHashMap<>();
        grants.workspace().forEach((role, values) -> workspace.put(role.value(), sorted(values, Permission::value)));
        Map<String, List<String>> inProjects = new LinkedHashMap<>();
        grants.inProjects().forEach((role, values) -> inProjects.put(role.value(),
                sorted(values, ProjectPermission::value)));
        Map<String, List<String>> projectRoles = new LinkedHashMap<>();
        grants.projectRoles().forEach((role, values) -> projectRoles.put(role.value(),
                sorted(values, ProjectPermission::value)));
        projectRoles.put(RoleGrants.NO_PROJECT_ROLE, sorted(grants.noProjectRole(), ProjectPermission::value));
        return new MatrixResponse(workspace, inProjects, projectRoles,
                Map.of(Role.ADMIN.value(), sorted(RoleGrants.ADMIN_ALWAYS, Permission::value)),
                sorted(RoleGrants.ADMIN_ONLY, Permission::value), currentUser.can(Permission.MANAGE_PERMISSIONS),
                version(grants));
    }

    /** A fingerprint of the matrix's contents: changes whenever any role's permissions change. */
    static String version(RoleGrants grants) {
        List<String> rows = new ArrayList<>();
        grants.workspace().forEach((role, values) -> values.forEach(p -> rows.add("w/" + role.value() + "/" + p.value())));
        grants.inProjects().forEach((role, values) -> values.forEach(p -> rows.add("p/" + role.value() + "/" + p.value())));
        grants.projectRoles().forEach((role, values) -> values.forEach(p -> rows.add("r/" + role.value() + "/" + p.value())));
        grants.noProjectRole().forEach(p -> rows.add("r/" + RoleGrants.NO_PROJECT_ROLE + "/" + p.value()));
        rows.sort(null);
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(String.join("\n", rows).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 12);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The audit entries for a change: as few as fit the summary column, so nothing is cut off
     * (a role whose change alone is too long is split over entries).
     */
    static List<String> auditSummaries(List<String> changes) {
        int room = AUDIT_SUMMARY_MAX - AUDIT_PREFIX.length();
        List<String> summaries = new ArrayList<>();
        StringBuilder current = null;
        for (String change : changes) {
            for (String piece : fit(change, room)) {
                if (current != null && current.length() + 2 + piece.length() <= AUDIT_SUMMARY_MAX) {
                    current.append("; ").append(piece);
                } else {
                    if (current != null) {
                        summaries.add(current.toString());
                    }
                    current = new StringBuilder(AUDIT_PREFIX).append(piece);
                }
            }
        }
        if (current != null) {
            summaries.add(current.toString());
        }
        return summaries;
    }

    /** "Member: +a, +b, ..." in pieces of at most room characters, each naming the role. */
    private static List<String> fit(String change, int room) {
        if (change.length() <= room) {
            return List.of(change);
        }
        int colon = change.indexOf(": ");
        String who = change.substring(0, colon) + ": ";
        List<String> pieces = new ArrayList<>();
        StringBuilder piece = new StringBuilder(who);
        for (String part : change.substring(colon + 2).split(", ")) {
            if (piece.length() > who.length() && piece.length() + 2 + part.length() > room) {
                pieces.add(piece.toString());
                piece = new StringBuilder(who);
            }
            if (piece.length() > who.length()) {
                piece.append(", ");
            }
            piece.append(part);
        }
        pieces.add(piece.toString());
        return pieces;
    }

    private static <E> List<String> sorted(Collection<E> values, Function<E, String> value) {
        return values.stream().map(value).sorted().toList();
    }

    /** "Manager in projects: +releases.deploy", one per role that changed. */
    static List<String> describeChanges(RoleGrants before, RoleGrants after) {
        List<String> changes = new ArrayList<>();
        for (Role role : Role.values()) {
            describe(changes, capitalized(role.value()), before.workspace(role), after.workspace(role), Permission::value);
            describe(changes, capitalized(role.value()) + " in projects", before.inProjects(role),
                    after.inProjects(role), ProjectPermission::value);
        }
        for (ProjectRole role : ProjectRole.values()) {
            describe(changes, role.label(), before.projectRole(role), after.projectRole(role), ProjectPermission::value);
        }
        describe(changes, "No project role", before.projectRole(null), after.projectRole(null), ProjectPermission::value);
        return changes;
    }

    private static <E> void describe(List<String> changes, String who, Set<E> before, Set<E> after,
            Function<E, String> value) {
        List<String> parts = new ArrayList<>();
        after.stream().filter(item -> !before.contains(item)).map(value).sorted().forEach(item -> parts.add("+" + item));
        before.stream().filter(item -> !after.contains(item)).map(value).sorted().forEach(item -> parts.add("−" + item));
        if (!parts.isEmpty()) {
            changes.add(who + ": " + String.join(", ", parts));
        }
    }

    private static String capitalized(String value) {
        return Character.toUpperCase(value.charAt(0)) + value.substring(1);
    }
}
