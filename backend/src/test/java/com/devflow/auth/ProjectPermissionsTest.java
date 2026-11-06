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

    private static final RoleGrants DEFAULTS = RoleGrants.defaults();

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
            List<String> actual = ProjectPermissions.of(DEFAULTS, role, row.get("member").asBoolean(), projectRole).stream()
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
        Set<ProjectPermission> both = ProjectPermissions.granted(DEFAULTS, Role.MEMBER, true,
                Set.of(ProjectRole.FRONTEND_DEVELOPER, ProjectRole.QA_ENGINEER));
        assertThat(both).contains(VERIFY_BUGS, RUN_QA, UPDATE_TASKS).doesNotContain(ASSIGN_TASKS);
    }

    @Test
    void restrictionsOnlyTakeAwayAndNeverTheView() {
        Result lead = ProjectPermissions.calculate(DEFAULTS, Role.MEMBER,
                Membership.of(ProjectRole.TECH_LEAD, Set.of(DEPLOY, ASSIGN_TASKS, VIEW)));
        assertThat(lead.effective()).contains(VIEW, CLOSE_BUGS, VERIFY_BUGS).doesNotContain(DEPLOY, ASSIGN_TASKS);
        assertThat(lead.granted()).contains(DEPLOY);
        assertThat(lead.isRestricted(DEPLOY)).isTrue();
        assertThat(lead.isRestricted(VIEW)).as("projects.view can't be restricted").isFalse();

        // A restriction never adds: a developer restricted from deploying still can't deploy, nothing else changes.
        Result developer = ProjectPermissions.calculate(DEFAULTS, Role.MEMBER,
                Membership.of(ProjectRole.FRONTEND_DEVELOPER, Set.of(DEPLOY)));
        assertThat(developer.effective())
                .isEqualTo(ProjectPermissions.of(DEFAULTS, Role.MEMBER, true, ProjectRole.FRONTEND_DEVELOPER));
    }

    @Test
    void restrictionsApplyToAdminsWhoAreMembersButNotToOutsiders() {
        Result restrictedAdmin = ProjectPermissions.calculate(DEFAULTS, Role.ADMIN,
                Membership.of(ProjectRole.TECH_LEAD, Set.of(VERIFY_BUGS, DEPLOY)));
        assertThat(restrictedAdmin.effective()).doesNotContain(VERIFY_BUGS, DEPLOY).contains(CLOSE_BUGS);

        Result outsider = ProjectPermissions.calculate(DEFAULTS, Role.ADMIN,
                new Membership(false, Set.of(ProjectRole.QA_ENGINEER), Set.of(DEPLOY)));
        assertThat(outsider.restricted()).as("restrictions belong to a membership").isEmpty();
        assertThat(outsider.effective()).contains(DEPLOY).doesNotContain(VERIFY_BUGS);
    }

    @Test
    void ownershipNeedsTheBasePermissionAndNoRestriction() {
        Result developer = ProjectPermissions.calculate(DEFAULTS, Role.MEMBER,
                Membership.of(ProjectRole.BACKEND_DEVELOPER, Set.of()));
        assertThat(developer.hasOrOwns(CLOSE_BUGS, true, ProjectPermission.UPDATE_BUGS)).isTrue();
        assertThat(developer.hasOrOwns(CLOSE_BUGS, false, ProjectPermission.UPDATE_BUGS)).isFalse();

        Result cantEdit = ProjectPermissions.calculate(DEFAULTS, Role.MEMBER,
                Membership.of(ProjectRole.BACKEND_DEVELOPER, Set.of(ProjectPermission.UPDATE_BUGS)));
        assertThat(cantEdit.hasOrOwns(CLOSE_BUGS, true, ProjectPermission.UPDATE_BUGS)).isFalse();

        Result viewer = ProjectPermissions.calculate(DEFAULTS, Role.VIEWER, Membership.of(ProjectRole.QA_ENGINEER, Set.of()));
        assertThat(viewer.hasOrOwns(CLOSE_BUGS, true, ProjectPermission.UPDATE_BUGS)).isFalse();
    }

    // ---------- A configured matrix ----------

    /** The defaults with one change: {@code change} edits copies of the maps. */
    private static RoleGrants changed(java.util.function.Consumer<Maps> change) {
        Maps maps = new Maps(new java.util.EnumMap<>(DEFAULTS.workspace()), new java.util.EnumMap<>(DEFAULTS.inProjects()),
                new java.util.EnumMap<>(DEFAULTS.projectRoles()), java.util.EnumSet.copyOf(DEFAULTS.noProjectRole()));
        maps.workspace().replaceAll((role, values) -> values.isEmpty() ? java.util.EnumSet.noneOf(Permission.class)
                : java.util.EnumSet.copyOf(values));
        maps.inProjects().replaceAll((role, values) -> java.util.EnumSet.copyOf(values));
        maps.projectRoles().replaceAll((role, values) -> values.isEmpty()
                ? java.util.EnumSet.noneOf(ProjectPermission.class) : java.util.EnumSet.copyOf(values));
        change.accept(maps);
        return new RoleGrants(maps.workspace(), maps.inProjects(), maps.projectRoles(), maps.noProjectRole());
    }

    private record Maps(java.util.Map<Role, Set<Permission>> workspace, java.util.Map<Role, Set<ProjectPermission>> inProjects,
            java.util.Map<ProjectRole, Set<ProjectPermission>> projectRoles, Set<ProjectPermission> noProjectRole) {
    }

    @Test
    void aModuleViewTurnedOffHidesTheModuleAndItsActions() {
        RoleGrants noQa = changed(maps -> maps.projectRoles().get(ProjectRole.UI_UX_DESIGNER)
                .add(ProjectPermission.VIEW_QA)); // nothing changes yet: members see QA anyway
        assertThat(ProjectPermissions.of(noQa, Role.MEMBER, true, ProjectRole.UI_UX_DESIGNER)).contains(ProjectPermission.VIEW_QA);

        RoleGrants hidden = changed(maps -> maps.inProjects().get(Role.MEMBER).remove(ProjectPermission.VIEW_QA));
        Set<ProjectPermission> designer = ProjectPermissions.of(hidden, Role.MEMBER, true, ProjectRole.UI_UX_DESIGNER);
        assertThat(designer).doesNotContain(ProjectPermission.VIEW_QA).contains(ProjectPermission.VIEW_BUGS);
        // A QA Engineer still runs tests (their role gives qa.execute) but can't without seeing the QA Center.
        Set<ProjectPermission> tester = ProjectPermissions.of(hidden, Role.MEMBER, true, ProjectRole.QA_ENGINEER);
        assertThat(tester).doesNotContain(ProjectPermission.VIEW_QA, RUN_QA, ProjectPermission.CREATE_TESTS)
                .contains(VERIFY_BUGS); // verifying a fix is Issues & Bugs'
        // Giving QA Engineers qa.view brings both back.
        RoleGrants qaOnly = changed(maps -> {
            maps.inProjects().get(Role.MEMBER).remove(ProjectPermission.VIEW_QA);
            maps.projectRoles().get(ProjectRole.QA_ENGINEER).add(ProjectPermission.VIEW_QA);
        });
        assertThat(ProjectPermissions.of(qaOnly, Role.MEMBER, true, ProjectRole.QA_ENGINEER))
                .contains(ProjectPermission.VIEW_QA, RUN_QA);
        // A restriction on the view switches the module off for one member.
        Result restricted = ProjectPermissions.calculate(DEFAULTS, Role.MEMBER,
                Membership.of(ProjectRole.QA_ENGINEER, Set.of(ProjectPermission.VIEW_QA)));
        assertThat(restricted.has(RUN_QA)).isFalse();
        assertThat(restricted.effective()).doesNotContain(ProjectPermission.VIEW_QA, RUN_QA);
    }

    @Test
    void anAdminWithoutEveryProjectOnlySeesTheirOwn() {
        RoleGrants ownOnly = changed(maps -> maps.workspace().get(Role.ADMIN).remove(Permission.WORK_IN_ANY_PROJECT));
        assertThat(ProjectPermissions.of(ownOnly, Role.ADMIN, false, null)).isEmpty();
        assertThat(ProjectPermissions.of(ownOnly, Role.ADMIN, true, null)).contains(VIEW, DEPLOY, ASSIGN_TASKS);
        assertThat(ProjectPermissions.of(DEFAULTS, Role.ADMIN, false, null)).contains(VIEW, DEPLOY);
    }

    @Test
    void aViewerWorksOnlyWhenTheirRoleIsGivenWorkInTheirProjects() {
        RoleGrants writes = changed(maps -> maps.inProjects().get(Role.VIEWER).add(ProjectPermission.CREATE_BUGS));
        assertThat(ProjectPermissions.of(writes, Role.VIEWER, true, ProjectRole.QA_ENGINEER))
                .as("still read-only: viewers don't work in projects").doesNotContain(ProjectPermission.CREATE_BUGS, RUN_QA);
        RoleGrants works = changed(maps -> {
            maps.workspace().get(Role.VIEWER).add(Permission.WORK_IN_OWN_PROJECTS);
            maps.inProjects().get(Role.VIEWER).add(ProjectPermission.CREATE_BUGS);
        });
        assertThat(ProjectPermissions.of(works, Role.VIEWER, true, null)).contains(ProjectPermission.CREATE_BUGS)
                .doesNotContain(UPDATE_TASKS);
        assertThat(ProjectPermissions.works(works, Role.VIEWER, true)).isTrue();
    }

    @Test
    void theGuardrailsKeepAnAdminAndPermissionsWithAdmins() {
        assertThat(changed(maps -> maps.workspace().get(Role.ADMIN).remove(Permission.MANAGE_PERMISSIONS))
                .lockedViolations()).singleElement().asString().contains("permissions.manage");
        assertThat(changed(maps -> maps.workspace().get(Role.ADMIN).remove(Permission.MANAGE_USERS))
                .lockedViolations()).singleElement().asString().contains("users.manage");
        assertThat(changed(maps -> maps.workspace().get(Role.MANAGER).add(Permission.MANAGE_PERMISSIONS))
                .lockedViolations()).singleElement().asString().contains("Only the admin role");
        // Everything else can change: the admin role may lose system settings, a manager may manage people.
        assertThat(changed(maps -> {
            maps.workspace().get(Role.ADMIN).remove(Permission.MANAGE_SYSTEM_SETTINGS);
            maps.workspace().get(Role.MANAGER).add(Permission.MANAGE_USERS);
        }).lockedViolations()).isEmpty();
    }
}
