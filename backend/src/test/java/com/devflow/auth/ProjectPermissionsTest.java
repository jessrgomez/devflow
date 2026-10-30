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
import static org.assertj.core.api.Assertions.assertThat;

import com.devflow.project.ProjectRole;
import org.junit.jupiter.api.Test;

class ProjectPermissionsTest {

    @Test
    void outsidersGetNothingExceptAdminsAndManagers() {
        assertThat(ProjectPermissions.of(Role.MEMBER, false, null)).isEmpty();
        assertThat(ProjectPermissions.of(Role.VIEWER, false, null)).isEmpty();
        assertThat(ProjectPermissions.of(Role.MANAGER, false, null))
                .contains(VIEW, EDIT_TASKS, ASSIGN_TASKS, TRIAGE_BUGS, CLOSE_BUGS, RUN_QA, MANAGE_RELEASES,
                        MANAGE_MEMBERS);
    }

    @Test
    void adminsAndManagersNeverVerifyWithoutAProjectRoleForIt() {
        assertThat(ProjectPermissions.of(Role.ADMIN, false, null)).doesNotContain(VERIFY_BUGS);
        assertThat(ProjectPermissions.of(Role.ADMIN, true, ProjectRole.TECH_LEAD)).contains(VERIFY_BUGS);
        assertThat(ProjectPermissions.of(Role.MANAGER, true, ProjectRole.PROJECT_MANAGER)).doesNotContain(VERIFY_BUGS);
        // A project role is ignored for someone who isn't a member.
        assertThat(ProjectPermissions.of(Role.ADMIN, false, ProjectRole.QA_ENGINEER)).doesNotContain(VERIFY_BUGS);
    }

    @Test
    void viewersOnlyViewTheirProjectsWhateverTheirRole() {
        assertThat(ProjectPermissions.of(Role.VIEWER, true, ProjectRole.PROJECT_MANAGER)).containsExactly(VIEW);
        assertThat(ProjectPermissions.of(Role.VIEWER, true, null)).containsExactly(VIEW);
    }

    @Test
    void eachProjectRoleGetsItsShare() {
        assertThat(ProjectPermissions.of(Role.MEMBER, true, null))
                .containsExactlyInAnyOrder(VIEW, EDIT_TASKS, CHAT, RUN_QA);
        assertThat(ProjectPermissions.of(Role.MEMBER, true, ProjectRole.FRONTEND_DEVELOPER))
                .containsExactlyInAnyOrder(VIEW, EDIT_TASKS, CHAT);
        assertThat(ProjectPermissions.of(Role.MEMBER, true, ProjectRole.UI_UX_DESIGNER))
                .containsExactlyInAnyOrder(VIEW, EDIT_TASKS, CHAT);
        assertThat(ProjectPermissions.of(Role.MEMBER, true, ProjectRole.QA_ENGINEER))
                .containsExactlyInAnyOrder(VIEW, EDIT_TASKS, CHAT, RUN_QA, VERIFY_BUGS);
        assertThat(ProjectPermissions.of(Role.MEMBER, true, ProjectRole.PROJECT_MANAGER))
                .containsExactlyInAnyOrder(VIEW, EDIT_TASKS, CHAT, ASSIGN_TASKS, TRIAGE_BUGS, CLOSE_BUGS,
                        MANAGE_RELEASES, MANAGE_MEMBERS);
        assertThat(ProjectPermissions.of(Role.MEMBER, true, ProjectRole.TEAM_LEAD))
                .containsExactlyInAnyOrder(VIEW, EDIT_TASKS, CHAT, ASSIGN_TASKS, TRIAGE_BUGS, CLOSE_BUGS,
                        VERIFY_BUGS, RUN_QA, MANAGE_MEMBERS);
        assertThat(ProjectPermissions.of(Role.MEMBER, true, ProjectRole.TECH_LEAD))
                .containsExactlyInAnyOrder(VIEW, EDIT_TASKS, CHAT, ASSIGN_TASKS, TRIAGE_BUGS, CLOSE_BUGS,
                        VERIFY_BUGS, RUN_QA, MANAGE_RELEASES);
    }
}
