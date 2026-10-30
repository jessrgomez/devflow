package com.devflow.auth;

import com.devflow.common.CurrentUser;
import com.devflow.common.ForbiddenException;
import com.devflow.project.Project;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Who may see and change what. Called by the services before every read of a project's data
 * and every change, so the rules hold no matter which client calls the API.
 *
 *   - Seeing a project: admins and managers see every project; everyone else (viewers too) sees
 *     the projects they're members of. Records of other projects are refused (403) and left out of
 *     lists, search and live updates.
 *   - Doing something in a project: the permissions ProjectPermissions gives the signed-in user
 *     there (workspace role + membership + project role).
 *
 * The role and memberships are read from the database on every request, so a change applies to
 * the next request. The frontend gets the same permissions (GET /api/projects/permissions) to
 * hide or disable buttons, but that's only for a clear UI: this class is what enforces them.
 */
@Component
public class AccessPolicy {

    static final String VIEWER_MESSAGE = "Your role (viewer) can see your projects but not make changes.";
    static final String NOT_A_MEMBER_MESSAGE = "You’re not a member of this project.";

    private final CurrentUser currentUser;

    public AccessPolicy(CurrentUser currentUser) {
        this.currentUser = currentUser;
    }

    /** The signed-in user's permissions in this project (empty when they can't see it). */
    public Set<ProjectPermission> permissionsIn(Project project) {
        return ProjectPermissions.of(currentUser.role(), project.hasMember(currentUser.id()),
                project.roleOf(currentUser.id()).orElse(null));
    }

    public boolean has(Project project, ProjectPermission permission) {
        return permissionsIn(project).contains(permission);
    }

    /** 403 with {@code message} unless the user has the permission (or the viewer/member message if they can't work here at all). */
    public void require(Project project, ProjectPermission permission, String message) {
        Set<ProjectPermission> permissions = permissionsIn(project);
        if (permissions.contains(permission)) {
            return;
        }
        if (!permissions.contains(ProjectPermission.VIEW)) {
            throw new ForbiddenException(NOT_A_MEMBER_MESSAGE);
        }
        if (!permissions.contains(ProjectPermission.EDIT_TASKS)) {
            throw new ForbiddenException(VIEWER_MESSAGE);
        }
        throw new ForbiddenException(message);
    }

    // ---------- Seeing projects ----------

    /** Admins and managers see every project. */
    public boolean seesEveryProject() {
        return currentUser.can(Permission.WORK_IN_ANY_PROJECT);
    }

    public boolean canView(Project project) {
        return seesEveryProject() || project.hasMember(currentUser.id());
    }

    /** Reading a project's data (tasks, bugs, tests, chat, releases...). */
    public void requireView(Project project) {
        if (!canView(project)) {
            throw new ForbiddenException(NOT_A_MEMBER_MESSAGE);
        }
    }

    // ---------- Projects and members ----------

    /** Creating projects and changing their name, color or members. */
    public void requireManageProjects() {
        if (!canManageProjects()) {
            throw new ForbiddenException("Only managers and admins can create or change projects.");
        }
    }

    public boolean canManageProjects() {
        return currentUser.can(Permission.MANAGE_PROJECTS);
    }

    /**
     * Who can change a project's members and their project roles: managers and admins, and the
     * project's own Project Manager or Team Lead (a project role never lifts a viewer).
     */
    public void requireManageMembers(Project project) {
        require(project, ProjectPermission.MANAGE_MEMBERS,
                "Only managers, admins and the project’s Project Manager or Team Lead can change its members.");
    }

    public boolean canManageMembers(Project project) {
        return has(project, ProjectPermission.MANAGE_MEMBERS);
    }

    // ---------- Working in a project ----------

    /** Tasks, bugs and comments inside a project. */
    public void requireWorkIn(Project project) {
        requireWorkIn(project, "Only members of this project can make changes here.");
    }

    /** Same, with the message to show a member of another project (e.g. "can post here"). */
    public void requireWorkIn(Project project, String notAMemberMessage) {
        if (canWorkIn(project)) {
            return;
        }
        throw new ForbiddenException(currentUser.can(Permission.WORK_IN_OWN_PROJECTS) ? notAMemberMessage
                : VIEWER_MESSAGE);
    }

    public boolean canWorkIn(Project project) {
        return has(project, ProjectPermission.EDIT_TASKS);
    }

    /** Accounts, roles and passwords of other people. */
    public void requireManageUsers() {
        if (!currentUser.can(Permission.MANAGE_USERS)) {
            throw new ForbiddenException("Only admins can manage people and roles.");
        }
    }
}
