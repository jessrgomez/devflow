package com.devflow.auth;

import com.devflow.project.ProjectRole;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * The permission map: what a person may do in one project. Their effective permissions are
 * calculated, in this order, from
 *
 *   1. their workspace role (users.role) and what the role permission matrix gives it (RoleGrants):
 *      whether they see every project (projects.work_in_any; admins by default) or their own, whether
 *      they work there (projects.work_in_own; not viewers by default), and the project permissions the
 *      workspace role gives there (inProjects)
 *   2. whether they're a member of the project (project_members)
 *   3. their project role(s) there (project_members.project_role; none is fine): what the matrix
 *      gives each, added where they work (someone who doesn't work there keeps the view keys only)
 *   4. resource ownership or assignment: checked where the record is (see "Ownership" below)
 *   5. explicit restrictions on their membership (project_members.restrictions), which only take
 *      permissions away, never add them, and win over ownership
 *
 * An action of a module needs that module's view key too (ProjectPermission#requiredView): turning
 * qa.view off also stops qa.execute.
 *
 * The default matrix (RoleGrants.defaults(), unchanged from before it was configurable):
 *
 *   permission               PM  Team lead  Tech lead  Developers  UI/UX  QA  no role  admin (every project) / manager (theirs)
 *   projects.view, *.view    ✓   ✓          ✓          ✓           ✓      ✓   ✓        ✓ (viewers too)
 *   tasks.create, .update    ✓   ✓          ✓          ✓           ✓      ✓   ✓        ✓
 *   bugs.create, .update     ✓   ✓          ✓          ✓           ✓      ✓   ✓        ✓
 *   bugs.reopen              ✓   ✓          ✓          ✓           ✓      ✓   ✓        ✓
 *   chat.send                ✓   ✓          ✓          ✓           ✓      ✓   ✓        ✓
 *   chat.manage_channels     ✓   ✓          ✓          ✓           ✓      ✓   ✓        ✓
 *   tasks.assign, bugs.assign✓   ✓          ✓                                           ✓
 *   bugs.triage, bugs.close  ✓   ✓          ✓                                           ✓
 *   bugs.verify, qa.verify       ✓          ✓                              ✓            only with one of these roles
 *   tasks.review                 ✓          ✓                                           only with one of these roles
 *   qa.create, qa.execute        ✓          ✓                              ✓   ✓        ✓
 *   releases.manage          ✓              ✓                                           ✓
 *   releases.deploy                         ✓                                           ✓
 *   projects.manage_members  ✓   ✓                                                      ✓
 *   projects.update                                                                     ✓
 *   settings.manage_project  ✓                                                          ✓
 *
 * Someone with several project roles gets everything each of them gets.
 *
 * Ownership (checked by the services, with the record at hand, see Result.hasOrOwns: it needs
 * the base permission, and a restriction on either one switches it off):
 *   - anyone with tasks.update / bugs.update can take work themselves or give up their own
 *   - a bug's assignee starts the work and sends the fix to QA without bugs.triage
 *   - a bug's reporter closes it without bugs.close
 *   - nobody who worked on a fix verifies it, whatever their permissions
 *   - a private channel's members change who is in it (with chat.manage_channels)
 * Leaving a private channel you're in isn't a permission: anyone in it can, restricted or not.
 *
 * By default approvals (verifying a fix, passing a task's review or QA) are never granted by the
 * workspace role alone, so an admin can't approve QA without being one of the project's testers or
 * leads; whatever the matrix says, nobody approves work of their own (the workflows check that).
 * Restrictions apply to admins and managers who are members like to anyone else.
 * Pure functions of the matrix: unit tested in ProjectPermissionsTest against the same table as the
 * frontend mirror (src/utils/permissions.js), backend/src/test/resources/permission-matrix.json.
 */
public final class ProjectPermissions {

    private ProjectPermissions() {
    }

    /** Someone's place in a project: are they a member, with which project roles and restrictions. */
    public record Membership(boolean isMember, Set<ProjectRole> projectRoles, Set<ProjectPermission> restrictions) {

        public Membership {
            projectRoles = isMember ? copy(projectRoles, ProjectRole.class) : Set.of();
            restrictions = isMember ? copy(restrictions, ProjectPermission.class) : Set.of();
        }

        public static Membership none() {
            return new Membership(false, Set.of(), Set.of());
        }

        public static Membership of(ProjectRole projectRole, Set<ProjectPermission> restrictions) {
            return new Membership(true, projectRole == null ? Set.of() : Set.of(projectRole), restrictions);
        }

        private static <E extends Enum<E>> Set<E> copy(Collection<E> items, Class<E> type) {
            EnumSet<E> set = EnumSet.noneOf(type);
            if (items != null) {
                items.stream().filter(Objects::nonNull).forEach(set::add);
            }
            return Collections.unmodifiableSet(set);
        }
    }

    /**
     * granted: what roles and membership give; restricted: what the membership's restrictions take
     * away from that; effective(): what's left, which is what every check uses.
     */
    public record Result(Set<ProjectPermission> granted, Set<ProjectPermission> restricted) {

        public Set<ProjectPermission> effective() {
            EnumSet<ProjectPermission> effective = EnumSet.noneOf(ProjectPermission.class);
            granted.stream().filter(this::has).forEach(effective::add);
            return effective;
        }

        /** Granted, not restricted, and so is the module view it needs (see ProjectPermission#requiredView). */
        public boolean has(ProjectPermission permission) {
            ProjectPermission view = permission.requiredView();
            return holds(permission) && (view == null || holds(view));
        }

        private boolean holds(ProjectPermission permission) {
            return granted.contains(permission) && !restricted.contains(permission);
        }

        /** Restricted for this member (whether or not their roles would give it). */
        public boolean isRestricted(ProjectPermission permission) {
            return restricted.contains(permission);
        }

        /**
         * Ownership: the owner of a record (its assignee, reporter...) may take an action they
         * don't have the permission for, as long as they have {@code base} (e.g. bugs.update) and
         * {@code permission} isn't restricted for them.
         */
        public boolean hasOrOwns(ProjectPermission permission, boolean isOwner, ProjectPermission base) {
            return has(permission) || (isOwner && has(base) && !isRestricted(permission));
        }
    }

    /**
     * True if the workspace role and membership let the person change anything here at all (by
     * default: admins anywhere, managers and members in their projects, viewers nowhere).
     */
    public static boolean works(RoleGrants grants, Role role, boolean isMember) {
        return grants.has(role, Permission.WORK_IN_ANY_PROJECT)
                || (isMember && grants.has(role, Permission.WORK_IN_OWN_PROJECTS));
    }

    /** True if the person sees the project at all: a member, or their role sees every project. */
    public static boolean sees(RoleGrants grants, Role role, boolean isMember) {
        return isMember || grants.has(role, Permission.WORK_IN_ANY_PROJECT);
    }

    public static Result calculate(RoleGrants grants, Role role, Membership membership) {
        Set<ProjectPermission> granted = granted(grants, role, membership.isMember(), membership.projectRoles());
        EnumSet<ProjectPermission> restricted = EnumSet.noneOf(ProjectPermission.class);
        membership.restrictions().stream()
                .filter(ProjectPermission::isRestrictable)
                .forEach(restricted::add); // kept even if not granted: they also switch ownership off
        return new Result(Collections.unmodifiableSet(granted), Collections.unmodifiableSet(restricted));
    }

    /** The effective permissions of someone with at most one project role and no restrictions. */
    public static Set<ProjectPermission> of(RoleGrants grants, Role role, boolean isMember, ProjectRole projectRole) {
        return calculate(grants, role, new Membership(isMember, projectRole == null ? Set.of() : Set.of(projectRole),
                Set.of())).effective();
    }

    /** What the workspace role, membership and project roles give, before restrictions and module views. */
    public static Set<ProjectPermission> granted(RoleGrants grants, Role role, boolean isMember,
            Set<ProjectRole> projectRoles) {
        EnumSet<ProjectPermission> permissions = EnumSet.noneOf(ProjectPermission.class);
        if (!sees(grants, role, isMember)) {
            return permissions;
        }
        permissions.addAll(grants.inProjects(role));
        permissions.add(ProjectPermission.VIEW); // seeing the project is what being able to see it means
        if (isMember) {
            Set<ProjectRole> roles = projectRoles == null ? Set.of() : projectRoles;
            if (roles.isEmpty()) {
                permissions.addAll(grants.projectRole(null));
            }
            roles.forEach(projectRole -> permissions.addAll(grants.projectRole(projectRole)));
        }
        if (!works(grants, role, isMember)) {
            permissions.removeIf(permission -> !permission.keptWhenReadOnly()); // read-only (viewers, by default)
        }
        return permissions;
    }
}
