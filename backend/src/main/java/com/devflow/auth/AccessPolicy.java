package com.devflow.auth;

import com.devflow.common.CurrentUser;
import com.devflow.common.ForbiddenException;
import com.devflow.project.Project;
import com.devflow.project.ProjectRole;
import org.springframework.stereotype.Component;

/**
 * Who may change what. Called by the services before every change, so the
 * rules hold no matter which client calls the API. Reading is open to everyone
 * signed in: the workspace is visible to all of its people.
 *
 * The frontend applies the same rules (src/utils/permissions.js) to hide or
 * disable buttons, but that's only for a clear UI: this class is what enforces them.
 */
@Component
public class AccessPolicy {

    static final String VIEWER_MESSAGE = "Your role (viewer) can see everything but not make changes.";

    private final CurrentUser currentUser;

    public AccessPolicy(CurrentUser currentUser) {
        this.currentUser = currentUser;
    }

    /** Creating projects and changing their name, color or members. */
    public void requireManageProjects() {
        if (!currentUser.can(Permission.MANAGE_PROJECTS)) {
            throw new ForbiddenException("Only managers and admins can create or change projects.");
        }
    }

    /**
     * Who can change a project's members and their project roles: managers and admins, and the
     * project's own Project Manager or Team Lead (a project role never lifts a viewer).
     */
    public void requireManageMembers(Project project) {
        if (!canManageMembers(project)) {
            throw new ForbiddenException(
                    "Only managers, admins and the project’s Project Manager or Team Lead can change its members.");
        }
    }

    public boolean canManageMembers(Project project) {
        if (currentUser.can(Permission.MANAGE_PROJECTS)) {
            return true;
        }
        return currentUser.can(Permission.WORK_IN_OWN_PROJECTS)
                && project.roleOf(currentUser.id()).map(ProjectRole::managesMembers).orElse(false);
    }

    public boolean canManageProjects() {
        return currentUser.can(Permission.MANAGE_PROJECTS);
    }

    /** Tasks, test cases, results and channels inside a project. */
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
        return currentUser.can(Permission.WORK_IN_ANY_PROJECT)
                || (currentUser.can(Permission.WORK_IN_OWN_PROJECTS) && project.hasMember(currentUser.id()));
    }

    /** Accounts, roles and passwords of other people. */
    public void requireManageUsers() {
        if (!currentUser.can(Permission.MANAGE_USERS)) {
            throw new ForbiddenException("Only admins can manage people and roles.");
        }
    }
}
