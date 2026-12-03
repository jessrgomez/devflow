package com.devflow.auth;

import com.devflow.common.CurrentUser;
import com.devflow.common.ErrorCodes;
import com.devflow.common.ForbiddenException;
import com.devflow.project.Project;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Who may see and change what. Called by the services before every read of a project's data
 * and every change, so the rules hold no matter which client calls the API.
 *
 *   - Seeing a project: admins see every project; everyone else (managers and viewers too) sees
 *     the projects they're members of. Records of other projects are refused (403) and left out of
 *     lists, search and live updates.
 *   - Doing something in a project: the effective permissions ProjectPermissions calculates for
 *     the signed-in user there (workspace role, membership, project roles, restrictions), plus
 *     ownership of the record where the service checks it (ProjectPermissions.Result#hasOrOwns).
 *   - The workspace itself (projects, accounts): the workspace role's Permissions.
 *
 * The role, memberships and restrictions are read from the database on every request, so a
 * change applies to the next request. The frontend gets the same permissions (GET
 * /api/auth/session and /api/projects/permissions) to hide or disable buttons, but that's only
 * for a clear UI: this class is what enforces them.
 */
@Component
public class AccessPolicy {

    static final String VIEWER_MESSAGE = "Your workspace role can see your projects but not make changes.";
    static final String NOT_A_MEMBER_MESSAGE = "You’re not a member of this project.";

    private final CurrentUser currentUser;
    private final RoleGrantsStore grants;

    public AccessPolicy(CurrentUser currentUser, RoleGrantsStore grants) {
        this.currentUser = currentUser;
        this.grants = grants;
    }

    /** The signed-in user's permissions in this project, before and after restrictions. */
    public ProjectPermissions.Result accessIn(Project project) {
        return ProjectPermissions.calculate(grants.current(), currentUser.role(), project.membershipOf(currentUser.id()));
    }

    /** The signed-in user's effective permissions in this project (empty when they can't see it). */
    public Set<ProjectPermission> permissionsIn(Project project) {
        return accessIn(project).effective();
    }

    public boolean has(Project project, ProjectPermission permission) {
        return accessIn(project).has(permission);
    }

    /**
     * 403 unless the user has the permission. The message says why: not a member, a viewer,
     * restricted for them here, or {@code message} (their roles don't give it).
     */
    public void require(Project project, ProjectPermission permission, String message) {
        ProjectPermissions.Result access = accessIn(project);
        if (access.has(permission)) {
            return;
        }
        throw whyNot(project, access, permission, message);
    }

    /** Ownership: has the permission, or owns the record and has {@code base} (see Result#hasOrOwns). */
    public void requireOrOwns(Project project, ProjectPermission permission, boolean isOwner, ProjectPermission base,
            String message) {
        ProjectPermissions.Result access = accessIn(project);
        if (access.hasOrOwns(permission, isOwner, base)) {
            return;
        }
        throw whyNot(project, access, isOwner && !access.has(base) ? base : permission, message);
    }

    private ForbiddenException whyNot(Project project, ProjectPermissions.Result access,
            ProjectPermission permission, String message) {
        if (!access.granted().contains(ProjectPermission.VIEW)) {
            return notAMember(NOT_A_MEMBER_MESSAGE);
        }
        // Before the read-only check: a viewer's call permission (kept when read-only) can be restricted too.
        if (access.granted().contains(permission) && access.isRestricted(permission)) {
            return new ForbiddenException(restrictedMessage(project, permission), ErrorCodes.RESTRICTED);
        }
        if (!canWorkIn(project)) {
            return cantWork(NOT_A_MEMBER_MESSAGE);
        }
        return new ForbiddenException(message);
    }

    private static ForbiddenException notAMember(String message) {
        return new ForbiddenException(message, ErrorCodes.NOT_MEMBER);
    }

    /** Can't change things in the project: not a member, or a read-only workspace role. */
    private ForbiddenException cantWork(String notAMemberMessage) {
        return currentUser.can(Permission.WORK_IN_OWN_PROJECTS) ? notAMember(notAMemberMessage)
                : new ForbiddenException(VIEWER_MESSAGE, ErrorCodes.READ_ONLY);
    }

    /** "“Assign tasks” is turned off for you in Customer Portal. ..." */
    public static String restrictedMessage(Project project, ProjectPermission permission) {
        return "“" + permission.label() + "” is turned off for you in " + project.getName()
                + ". Ask its Project Manager or Team Lead if you need it.";
    }

    // ---------- Seeing projects ----------

    /** Admins see every project; everyone else the projects they're members of. */
    public boolean seesEveryProject() {
        return currentUser.can(Permission.WORK_IN_ANY_PROJECT);
    }

    public boolean canView(Project project) {
        return seesEveryProject() || project.hasMember(currentUser.id());
    }

    /** Reading a project's data (tasks, bugs, tests, chat, releases...). */
    public void requireView(Project project) {
        if (!canView(project)) {
            throw notAMember(NOT_A_MEMBER_MESSAGE);
        }
    }

    /** Seeing a module of the project (bugs.view, qa.view, chat.view, releases.view), after requireView. */
    public boolean canViewModule(Project project, ProjectPermission view) {
        return has(project, view);
    }

    /** 403 unless the user sees the project and this module of it. */
    public void requireModule(Project project, ProjectPermission view) {
        requireView(project);
        if (!has(project, view)) {
            ProjectPermissions.Result access = accessIn(project);
            throw access.isRestricted(view)
                    ? new ForbiddenException(restrictedMessage(project, view), ErrorCodes.RESTRICTED)
                    : new ForbiddenException("Your role can’t see " + MODULE_NAMES.getOrDefault(view, "this") + " in "
                            + project.getName() + ". Ask an admin if you need it.", ErrorCodes.MODULE_UNAVAILABLE);
        }
    }

    private static final java.util.Map<ProjectPermission, String> MODULE_NAMES = java.util.Map.of(
            ProjectPermission.VIEW_BUGS, "Issues & Bugs", ProjectPermission.VIEW_QA, "the QA Center",
            ProjectPermission.VIEW_CHAT, "Team Chat", ProjectPermission.VIEW_RELEASES, "Releases",
            ProjectPermission.VIEW_MEETINGS, "Meetings");

    // ---------- Working in a project ----------

    /**
     * The workspace role and membership let the user change things here at all (not a viewer, not
     * an outsider). Restrictions don't change this; each action then checks its own permission.
     */
    public boolean canWorkIn(Project project) {
        return ProjectPermissions.works(grants.current(), currentUser.role(), project.hasMember(currentUser.id()));
    }

    public void requireWorkIn(Project project) {
        requireWorkIn(project, "Only members of this project can make changes here.");
    }

    /** Same, with the message to show a member of another project (e.g. "can post here"). */
    public void requireWorkIn(Project project, String notAMemberMessage) {
        if (canWorkIn(project)) {
            return;
        }
        throw cantWork(notAMemberMessage);
    }

    // ---------- Projects and members ----------

    /** Workspace permissions (projects.create, users.manage...). */
    public boolean can(Permission permission) {
        return currentUser.can(permission);
    }

    public void requireWorkspace(Permission permission, String message) {
        if (!currentUser.can(permission)) {
            throw new ForbiddenException(message);
        }
    }

    public void requireCreateProjects() {
        requireWorkspace(Permission.CREATE_PROJECTS, "Only managers and admins can create or change projects.");
    }

    /** Managers and admins: run their projects, including their Project Manager and restrictions. */
    public boolean canManageProjects() {
        return currentUser.can(Permission.MANAGE_PROJECTS);
    }

    /**
     * Who can change a project's members, their project roles and restrictions: managers and
     * admins, and the project's own Project Manager or Team Lead (a project role never lifts a viewer).
     */
    public void requireManageMembers(Project project) {
        require(project, ProjectPermission.MANAGE_MEMBERS,
                "Only managers, admins and the project’s Project Manager or Team Lead can change its members.");
    }

    public boolean canManageMembers(Project project) {
        return has(project, ProjectPermission.MANAGE_MEMBERS);
    }

    /** A workspace permission of a role (someone else's), as the role permission matrix gives it. */
    public boolean roleCan(Role role, Permission permission) {
        return grants.current().has(role, permission);
    }

    /** True if someone with this workspace role can work in the projects they're a member of. */
    public boolean roleWorks(Role role) {
        return ProjectPermissions.works(grants.current(), role, true);
    }

    // ---------- People ----------

    /** Accounts, roles and passwords of other people. */
    public void requireManageUsers() {
        requireWorkspace(Permission.MANAGE_USERS, "Only admins can manage people and roles.");
    }
}
