package com.devflow.auth;

import static com.devflow.auth.ProjectPermission.ASSIGN_TASKS;
import static com.devflow.auth.ProjectPermission.CHAT;
import static com.devflow.auth.ProjectPermission.CLOSE_BUGS;
import static com.devflow.auth.ProjectPermission.EDIT_TASKS;
import static com.devflow.auth.ProjectPermission.MANAGE_MEMBERS;
import static com.devflow.auth.ProjectPermission.MANAGE_RELEASES;
import static com.devflow.auth.ProjectPermission.RUN_QA;
import static com.devflow.auth.ProjectPermission.TRIAGE_BUGS;
import static com.devflow.auth.ProjectPermission.VERIFY_BUGS;
import static com.devflow.auth.ProjectPermission.VIEW;
import static com.devflow.project.ProjectRole.BACKEND_DEVELOPER;
import static com.devflow.project.ProjectRole.FRONTEND_DEVELOPER;
import static com.devflow.project.ProjectRole.PROJECT_MANAGER;
import static com.devflow.project.ProjectRole.QA_ENGINEER;
import static com.devflow.project.ProjectRole.TEAM_LEAD;
import static com.devflow.project.ProjectRole.TECH_LEAD;
import static com.devflow.project.ProjectRole.UI_UX_DESIGNER;

import com.devflow.project.ProjectRole;
import java.util.EnumSet;
import java.util.Set;

/**
 * The permission map: what a person may do in a project, from
 *   - their workspace role (users.role): admins and managers work in every project, members only
 *     in their own, viewers nowhere (and a project role never changes that)
 *   - whether they're a member of the project
 *   - their project role in it (project_members.project_role; none is fine)
 *
 *   permission       PM  Team lead  Tech lead  Developers  UI/UX  QA  no role  admin/manager
 *   view             ✓   ✓          ✓          ✓           ✓      ✓   ✓        ✓ (every project)
 *   tasks.update     ✓   ✓          ✓          ✓           ✓      ✓   ✓        ✓
 *   chat.send        ✓   ✓          ✓          ✓           ✓      ✓   ✓        ✓
 *   tasks.assign     ✓   ✓          ✓                                           ✓
 *   bugs.triage      ✓   ✓          ✓                                           ✓
 *   bugs.close       ✓   ✓          ✓                                           ✓
 *   bugs.verify          ✓          ✓                              ✓            only with one of these roles
 *   qa.execute           ✓          ✓                              ✓   ✓        ✓
 *   releases.manage  ✓              ✓                                           ✓
 *   manage_members   ✓   ✓                                                      ✓
 *
 * Verifying a fix is never granted by the workspace role alone, so an admin can't approve QA
 * without being one of the project's testers or leads. Pure function: unit tested in
 * ProjectPermissionsTest; mirrored for display in src/utils/permissions.js.
 */
public final class ProjectPermissions {

    private static final Set<ProjectRole> LEADS = EnumSet.of(PROJECT_MANAGER, TEAM_LEAD, TECH_LEAD);
    private static final Set<ProjectRole> TESTERS = EnumSet.of(TEAM_LEAD, TECH_LEAD, QA_ENGINEER);
    private static final Set<ProjectRole> NO_QA = EnumSet.of(PROJECT_MANAGER, FRONTEND_DEVELOPER,
            BACKEND_DEVELOPER, UI_UX_DESIGNER);

    private ProjectPermissions() {
    }

    /**
     * @param projectRole the person's project role, or null (no role, or not a member)
     */
    public static Set<ProjectPermission> of(Role role, boolean isMember, ProjectRole projectRole) {
        boolean everyProject = role.has(Permission.WORK_IN_ANY_PROJECT);
        if (!everyProject && !isMember) {
            return EnumSet.noneOf(ProjectPermission.class);
        }
        Set<ProjectPermission> permissions = EnumSet.of(VIEW);
        boolean works = everyProject || role.has(Permission.WORK_IN_OWN_PROJECTS);
        if (!works) {
            return permissions; // viewers: read-only, whatever their project role
        }
        ProjectRole inProject = isMember ? projectRole : null;
        permissions.add(EDIT_TASKS);
        permissions.add(CHAT);
        if (everyProject || LEADS.contains(inProject)) {
            permissions.add(ASSIGN_TASKS);
            permissions.add(TRIAGE_BUGS);
            permissions.add(CLOSE_BUGS);
        }
        if (TESTERS.contains(inProject)) {
            permissions.add(VERIFY_BUGS);
        }
        if (everyProject || !NO_QA.contains(inProject)) {
            permissions.add(RUN_QA);
        }
        if (everyProject || inProject == PROJECT_MANAGER || inProject == TECH_LEAD) {
            permissions.add(MANAGE_RELEASES);
        }
        if (role.has(Permission.MANAGE_PROJECTS) || inProject == PROJECT_MANAGER || inProject == TEAM_LEAD) {
            permissions.add(MANAGE_MEMBERS);
        }
        return permissions;
    }
}
