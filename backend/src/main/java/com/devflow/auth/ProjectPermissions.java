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
import static com.devflow.auth.ProjectPermission.MANAGE_MEMBERS;
import static com.devflow.auth.ProjectPermission.MANAGE_PROJECT_SETTINGS;
import static com.devflow.auth.ProjectPermission.MANAGE_RELEASES;
import static com.devflow.auth.ProjectPermission.REOPEN_BUGS;
import static com.devflow.auth.ProjectPermission.REVIEW_TASKS;
import static com.devflow.auth.ProjectPermission.RUN_QA;
import static com.devflow.auth.ProjectPermission.TRIAGE_BUGS;
import static com.devflow.auth.ProjectPermission.UPDATE_BUGS;
import static com.devflow.auth.ProjectPermission.UPDATE_PROJECT;
import static com.devflow.auth.ProjectPermission.UPDATE_TASKS;
import static com.devflow.auth.ProjectPermission.VERIFY_BUGS;
import static com.devflow.auth.ProjectPermission.VERIFY_TASKS;
import static com.devflow.auth.ProjectPermission.VIEW;
import static com.devflow.project.ProjectRole.BACKEND_DEVELOPER;
import static com.devflow.project.ProjectRole.FRONTEND_DEVELOPER;
import static com.devflow.project.ProjectRole.PROJECT_MANAGER;
import static com.devflow.project.ProjectRole.QA_ENGINEER;
import static com.devflow.project.ProjectRole.TEAM_LEAD;
import static com.devflow.project.ProjectRole.TECH_LEAD;
import static com.devflow.project.ProjectRole.UI_UX_DESIGNER;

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
 *   1. their workspace role (users.role): admins work in every project, managers and members in the
 *      projects they're members of (managers with the leads' permissions there), viewers nowhere; a
 *      project role never lifts that
 *   2. whether they're a member of the project (project_members)
 *   3. their project role(s) there (project_members.project_role; none is fine)
 *   4. resource ownership or assignment: checked where the record is (see "Ownership" below)
 *   5. explicit restrictions on their membership (project_members.restrictions), which only take
 *      permissions away, never add them, and win over ownership
 *
 *   permission               PM  Team lead  Tech lead  Developers  UI/UX  QA  no role  admin (every project) / manager (theirs)
 *   projects.view            ✓   ✓          ✓          ✓           ✓      ✓   ✓        ✓ (every project)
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
 * Approvals (verifying a fix, passing a task's review or QA) are never granted by the workspace role alone, so an admin can't approve QA
 * without being one of the project's testers or leads, and restrictions apply to admins and
 * managers who are members like to anyone else: being an admin bypasses no workflow check.
 * Pure functions: unit tested in ProjectPermissionsTest against the same table as the frontend
 * mirror (src/utils/permissions.js), backend/src/test/resources/permission-matrix.json.
 */
public final class ProjectPermissions {

    private static final Set<ProjectRole> LEADS = EnumSet.of(PROJECT_MANAGER, TEAM_LEAD, TECH_LEAD);
    private static final Set<ProjectRole> TESTERS = EnumSet.of(TEAM_LEAD, TECH_LEAD, QA_ENGINEER);
    private static final Set<ProjectRole> REVIEWERS = EnumSet.of(TEAM_LEAD, TECH_LEAD);
    private static final Set<ProjectRole> NO_QA = EnumSet.of(PROJECT_MANAGER, FRONTEND_DEVELOPER,
            BACKEND_DEVELOPER, UI_UX_DESIGNER);
    private static final Set<ProjectRole> RELEASE_PLANNERS = EnumSet.of(PROJECT_MANAGER, TECH_LEAD);
    private static final Set<ProjectRole> DEPLOYERS = EnumSet.of(TECH_LEAD);
    private static final Set<ProjectRole> MEMBER_MANAGERS = EnumSet.of(PROJECT_MANAGER, TEAM_LEAD);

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
            EnumSet<ProjectPermission> effective = granted.isEmpty() ? EnumSet.noneOf(ProjectPermission.class)
                    : EnumSet.copyOf(granted);
            effective.removeAll(restricted);
            return effective;
        }

        public boolean has(ProjectPermission permission) {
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

    /** True if the workspace role and membership let the person change anything here at all (admins: anywhere). */
    public static boolean works(Role role, boolean isMember) {
        return role.has(Permission.WORK_IN_ANY_PROJECT) || (isMember && role.has(Permission.WORK_IN_OWN_PROJECTS));
    }

    public static Result calculate(Role role, Membership membership) {
        Set<ProjectPermission> granted = granted(role, membership.isMember(), membership.projectRoles());
        EnumSet<ProjectPermission> restricted = EnumSet.noneOf(ProjectPermission.class);
        membership.restrictions().stream()
                .filter(ProjectPermission::isRestrictable)
                .forEach(restricted::add); // kept even if not granted: they also switch ownership off
        return new Result(Collections.unmodifiableSet(granted), Collections.unmodifiableSet(restricted));
    }

    /** The effective permissions of someone with at most one project role and no restrictions. */
    public static Set<ProjectPermission> of(Role role, boolean isMember, ProjectRole projectRole) {
        return granted(role, isMember, projectRole == null ? Set.of() : Set.of(projectRole));
    }

    /** What the workspace role, membership and project roles give, before restrictions. */
    public static Set<ProjectPermission> granted(Role role, boolean isMember, Set<ProjectRole> projectRoles) {
        boolean seesEvery = role.has(Permission.WORK_IN_ANY_PROJECT);
        if (!seesEvery && !isMember) {
            return EnumSet.noneOf(ProjectPermission.class);
        }
        // Admins anywhere, managers in their own projects: the leads' permissions (approvals excepted).
        boolean everyProject = role.has(Permission.MANAGE_PROJECTS);
        EnumSet<ProjectPermission> permissions = EnumSet.of(VIEW);
        if (!works(role, isMember)) {
            return permissions; // viewers: read-only, whatever their project role
        }
        Set<ProjectRole> roles = isMember ? projectRoles : Set.of();
        permissions.addAll(EnumSet.of(CREATE_TASKS, UPDATE_TASKS, CREATE_BUGS, UPDATE_BUGS, REOPEN_BUGS, CHAT,
                MANAGE_CHANNELS));
        if (everyProject || any(roles, LEADS)) {
            permissions.addAll(EnumSet.of(ASSIGN_TASKS, ASSIGN_BUGS, TRIAGE_BUGS, CLOSE_BUGS));
        }
        if (any(roles, TESTERS)) {
            permissions.add(VERIFY_BUGS);
            permissions.add(VERIFY_TASKS);
        }
        if (any(roles, REVIEWERS)) {
            permissions.add(REVIEW_TASKS); // approvals: never from the workspace role alone
        }
        if (everyProject || roles.isEmpty() || roles.stream().anyMatch(projectRole -> !NO_QA.contains(projectRole))) {
            permissions.add(CREATE_TESTS);
            permissions.add(RUN_QA);
        }
        if (everyProject || any(roles, RELEASE_PLANNERS)) {
            permissions.add(MANAGE_RELEASES);
        }
        if (everyProject || any(roles, DEPLOYERS)) {
            permissions.add(DEPLOY);
        }
        if (everyProject) {
            permissions.add(UPDATE_PROJECT);
        }
        if (everyProject || roles.contains(PROJECT_MANAGER)) {
            permissions.add(MANAGE_PROJECT_SETTINGS);
        }
        if (everyProject || any(roles, MEMBER_MANAGERS)) {
            permissions.add(MANAGE_MEMBERS);
        }
        return permissions;
    }

    private static boolean any(Set<ProjectRole> roles, Set<ProjectRole> wanted) {
        return roles.stream().anyMatch(wanted::contains);
    }
}
