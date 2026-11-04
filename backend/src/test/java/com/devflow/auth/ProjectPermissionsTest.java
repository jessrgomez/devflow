package com.devflow.auth;

import static com.devflow.auth.ProjectPermission.ASSIGN_TASKS;
import static com.devflow.auth.ProjectPermission.CLOSE_BUGS;
import static com.devflow.auth.ProjectPermission.DEPLOY;
import static com.devflow.auth.ProjectPermission.RUN_QA;
import static com.devflow.auth.ProjectPermission.UPDATE_TASKS;
import static com.devflow.auth.ProjectPermission.VERIFY_BUGS;
import static com.devflow.auth.ProjectPermission.VIEW;
import static org.assertj.core.api.Assertions.assertThat;

import com.devflow.auth.ProjectPermissions.Membership;
import com.devflow.auth.ProjectPermissions.Result;
import com.devflow.project.ProjectRole;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ProjectPermissionsTest {

    /** The same table the frontend mirror is tested against (src/utils/permissions.test.js). */
    @Test
    void matchesThePermissionMatrix() {
        JsonNode matrix = JsonMapper.builder().build().readTree(new File("src/test/resources/permission-matrix.json"));
        List<String> mismatches = new ArrayList<>();
        int rows = 0;
        for (JsonNode row : matrix.get("cases")) {
            rows++;
            Role role = Role.fromValue(row.get("role").asString()).orElseThrow();
            JsonNode projectRoleNode = row.get("projectRole");
            ProjectRole projectRole = projectRoleNode.isNull() ? null
                    : ProjectRole.fromValue(projectRoleNode.asString()).orElseThrow();
            List<String> expected = new ArrayList<>();
            row.get("permissions").forEach(key -> expected.add(key.asString()));
            List<String> actual = ProjectPermissions.of(role, row.get("member").asBoolean(), projectRole).stream()
                    .map(ProjectPermission::value).sorted().toList();
            if (!actual.equals(expected.stream().sorted().toList())) {
                mismatches.add(row.get("note").asString() + ": expected " + expected + " but got " + actual);
            }
        }
        assertThat(rows).isGreaterThan(10);
        assertThat(mismatches).isEmpty();
    }

    @Test
    void severalProjectRolesAddUp() {
        Set<ProjectPermission> both = ProjectPermissions.granted(Role.MEMBER, true,
                Set.of(ProjectRole.FRONTEND_DEVELOPER, ProjectRole.QA_ENGINEER));
        assertThat(both).contains(VERIFY_BUGS, RUN_QA, UPDATE_TASKS).doesNotContain(ASSIGN_TASKS);
    }

    @Test
    void restrictionsOnlyTakeAwayAndNeverTheView() {
        Result lead = ProjectPermissions.calculate(Role.MEMBER,
                Membership.of(ProjectRole.TECH_LEAD, Set.of(DEPLOY, ASSIGN_TASKS, VIEW)));
        assertThat(lead.effective()).contains(VIEW, CLOSE_BUGS, VERIFY_BUGS).doesNotContain(DEPLOY, ASSIGN_TASKS);
        assertThat(lead.granted()).contains(DEPLOY);
        assertThat(lead.isRestricted(DEPLOY)).isTrue();
        assertThat(lead.isRestricted(VIEW)).as("projects.view can't be restricted").isFalse();

        // A restriction never adds: a developer restricted from deploying still can't deploy, nothing else changes.
        Result developer = ProjectPermissions.calculate(Role.MEMBER,
                Membership.of(ProjectRole.FRONTEND_DEVELOPER, Set.of(DEPLOY)));
        assertThat(developer.effective())
                .isEqualTo(ProjectPermissions.of(Role.MEMBER, true, ProjectRole.FRONTEND_DEVELOPER));
    }

    @Test
    void restrictionsApplyToAdminsWhoAreMembersButNotToOutsiders() {
        Result restrictedAdmin = ProjectPermissions.calculate(Role.ADMIN,
                Membership.of(ProjectRole.TECH_LEAD, Set.of(VERIFY_BUGS, DEPLOY)));
        assertThat(restrictedAdmin.effective()).doesNotContain(VERIFY_BUGS, DEPLOY).contains(CLOSE_BUGS);

        Result outsider = ProjectPermissions.calculate(Role.ADMIN,
                new Membership(false, Set.of(ProjectRole.QA_ENGINEER), Set.of(DEPLOY)));
        assertThat(outsider.restricted()).as("restrictions belong to a membership").isEmpty();
        assertThat(outsider.effective()).contains(DEPLOY).doesNotContain(VERIFY_BUGS);
    }

    @Test
    void ownershipNeedsTheBasePermissionAndNoRestriction() {
        Result developer = ProjectPermissions.calculate(Role.MEMBER,
                Membership.of(ProjectRole.BACKEND_DEVELOPER, Set.of()));
        assertThat(developer.hasOrOwns(CLOSE_BUGS, true, ProjectPermission.UPDATE_BUGS)).isTrue();
        assertThat(developer.hasOrOwns(CLOSE_BUGS, false, ProjectPermission.UPDATE_BUGS)).isFalse();

        Result cantEdit = ProjectPermissions.calculate(Role.MEMBER,
                Membership.of(ProjectRole.BACKEND_DEVELOPER, Set.of(ProjectPermission.UPDATE_BUGS)));
        assertThat(cantEdit.hasOrOwns(CLOSE_BUGS, true, ProjectPermission.UPDATE_BUGS)).isFalse();

        Result viewer = ProjectPermissions.calculate(Role.VIEWER, Membership.of(ProjectRole.QA_ENGINEER, Set.of()));
        assertThat(viewer.hasOrOwns(CLOSE_BUGS, true, ProjectPermission.UPDATE_BUGS)).isFalse();
    }
}
