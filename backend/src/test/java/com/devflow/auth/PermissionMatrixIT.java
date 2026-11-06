package com.devflow.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The role permission matrix (Team & roles, Permissions): stored rules, who reads and changes it,
 * the guardrails, and that a change applies to the next request, API-wide. Demo people: Alex (u-1,
 * member; Frontend Developer in WEB, PAY, FLD), Priya (u-2, member; QA Engineer in WEB, PAY), Sofia
 * (u-4, manager; Project Manager in WEB, FLD), Daniel (u-5, admin; Tech Lead in WEB, PAY), Hana (u-6,
 * viewer; WEB, FLD).
 */
class PermissionMatrixIT extends ApiIntegrationTest {

    private static final String QA = "u-2";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private RoleGrantsStore store;

    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactions;

    /** The matrix as GET returns it (workspace, inProjects, projectRoles), editable. */
    private record Matrix(Map<String, List<String>> workspace, Map<String, List<String>> inProjects,
            Map<String, List<String>> projectRoles) {
    }

    private Matrix matrix() throws Exception {
        actAs(ADMIN);
        String body = getJson("/api/admin/permissions").andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
        tools.jackson.databind.JsonNode tree = JSON.readTree(body);
        TypeReference<Map<String, List<String>>> type = new TypeReference<>() {
        };
        return new Matrix(copy(JSON.treeToValue(tree.get("workspace"), type)),
                copy(JSON.treeToValue(tree.get("inProjects"), type)), copy(JSON.treeToValue(tree.get("projectRoles"), type)));
    }

    private static Map<String, List<String>> copy(Map<String, List<String>> part) {
        Map<String, List<String>> copy = new java.util.LinkedHashMap<>();
        part.forEach((role, values) -> copy.put(role, new ArrayList<>(values)));
        return copy;
    }

    /** Admin changes the matrix with {@code change}; returns the request's result. */
    private org.springframework.test.web.servlet.ResultActions change(Consumer<Matrix> change) throws Exception {
        Matrix matrix = matrix();
        change.accept(matrix);
        actAs(ADMIN);
        return putJson("/api/admin/permissions", JSON.writeValueAsString(matrix));
    }

    @Test
    void theStoredMatrixIsTheOneDevFlowHadBefore() {
        assertThat(store.load()).isEqualTo(RoleGrants.defaults());
        // So nothing changed for anyone: e.g. Alex's permissions in WEB.
        assertThat(ProjectPermissions.of(store.load(), Role.MEMBER, true, com.devflow.project.ProjectRole.FRONTEND_DEVELOPER))
                .contains(ProjectPermission.VIEW_QA, ProjectPermission.CHAT, ProjectPermission.CREATE_BUGS)
                .doesNotContain(ProjectPermission.RUN_QA, ProjectPermission.ASSIGN_TASKS);
    }

    @Test
    void adminsAndMemberManagersReadItOnlyAdminsChangeIt() throws Exception {
        actAs(ADMIN);
        getJson("/api/admin/permissions")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canManage").value(true))
                .andExpect(jsonPath("$.workspace.admin", hasItem("permissions.manage")))
                .andExpect(jsonPath("$.projectRoles.none", hasItem("qa.execute")))
                .andExpect(jsonPath("$.locked.admin", hasItem("users.manage")))
                .andExpect(jsonPath("$.adminOnly", hasItem("permissions.manage")));
        // Sofia manages WEB's members: she reads it (the members dialog shows what roles give), can't change it.
        actAs(MANAGER);
        getJson("/api/admin/permissions").andExpect(status().isOk()).andExpect(jsonPath("$.canManage").value(false));
        putJson("/api/admin/permissions", "{\"workspace\": {}, \"inProjects\": {}, \"projectRoles\": {}}")
                .andExpect(status().isForbidden());
        for (String userId : new String[] {MEMBER, VIEWER}) {
            actAs(userId);
            getJson("/api/admin/permissions").andExpect(status().isForbidden());
        }
    }

    @Test
    void theGuardrailsHold() throws Exception {
        change(m -> m.workspace().get("admin").remove("permissions.manage"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.permissions", containsString("always keeps")));
        change(m -> m.workspace().get("admin").remove("users.manage")).andExpect(status().isBadRequest());
        change(m -> m.workspace().get("manager").add("permissions.manage"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.permissions", containsString("Only the admin role")));
        change(m -> m.inProjects().get("member").add("projects.delete"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.permissions", containsString("Unknown project permission")));
        change(m -> m.projectRoles().get("qa_engineer").add("projects.view")).andExpect(status().isBadRequest());
        change(m -> m.projectRoles().put("owner", new ArrayList<>())).andExpect(status().isBadRequest());
        assertThat(store.load()).isEqualTo(RoleGrants.defaults());
        assertThat(count("select count(*) from audit_log where action = 'permissions.changed'")).isZero();
    }

    @Test
    void hidingAModuleAppliesToTheNextRequestEverywhere() throws Exception {
        // Members (not managers or admins) lose the QA Center; QA Engineers get it back through their role.
        change(m -> {
            m.inProjects().get("member").remove("qa.view");
            m.projectRoles().get("qa_engineer").add("qa.view");
        }).andExpect(status().isOk()).andExpect(jsonPath("$.inProjects.member", not(hasItem("qa.view"))));
        assertThat(count("select count(*) from audit_log where action = 'permissions.changed' and actor_id = 'u-5'"
                + " and summary like '%Member in projects: −qa.view%' and summary like '%QA Engineer: +qa.view%'"))
                .isEqualTo(1);

        actAs(MEMBER); // Alex, Frontend Developer: no QA Center
        getJson("/api/projects/permissions").andExpect(jsonPath("$.p-web", not(hasItem("qa.view"))));
        getJson("/api/projects/p-web/test-cases").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail", containsString("the QA Center")));
        getJson("/api/projects/p-web/test-results").andExpect(status().isForbidden());
        getJson("/api/projects/p-web/qa/summary").andExpect(status().isForbidden());
        postJson("/api/test-cases/tc-301/results", "{\"status\": \"passed\"}").andExpect(status().isForbidden());
        getJson("/api/search?q=checkout").andExpect(jsonPath("$.results[*].type", everyItem(not("testCase"))));
        getJson("/api/projects/p-web/tasks").andExpect(status().isOk()); // the board stays

        actAs(QA); // Priya, QA Engineer: still runs tests
        getJson("/api/projects/p-web/test-cases").andExpect(status().isOk());
        getJson("/api/projects/permissions").andExpect(jsonPath("$.p-web", hasItem("qa.execute")));

        actAs(MANAGER); // Sofia, manager: unchanged
        getJson("/api/projects/p-web/test-cases").andExpect(status().isOk());
    }

    @Test
    void hidingIssuesAndBugsAlsoTakesBugsOffTheBoardAndSearch() throws Exception {
        change(m -> m.inProjects().get("member").remove("bugs.view")).andExpect(status().isOk());
        actAs(MEMBER);
        getJson("/api/bugs?projectId=all").andExpect(jsonPath("$.items").isEmpty());
        getJson("/api/bugs?projectId=p-web").andExpect(status().isForbidden());
        getJson("/api/bugs/WEB-127").andExpect(status().isForbidden());
        getJson("/api/projects/p-web/tasks").andExpect(jsonPath("$[*].type", everyItem(not("bug"))));
        getJson("/api/tasks?assigneeId=u-1").andExpect(jsonPath("$[*].type", everyItem(not("bug"))));
        getJson("/api/search?q=WEB-127").andExpect(jsonPath("$.results[*].type", everyItem(not("bug"))));
        postJson("/api/projects/p-web/bugs", "{\"title\": \"Hidden\"}").andExpect(status().isForbidden());
        // Nor counted, nor seen through Releases' Git links or the QA Center's results.
        getJson("/api/projects/stats").andExpect(jsonPath("$[?(@.projectId == 'p-web')].openBugCount", everyItem(org.hamcrest.Matchers.is(0))));
        getJson("/api/projects/p-web/git-links").andExpect(status().isOk())
                .andExpect(jsonPath("$[*].taskId", not(hasItem("t-127"))))
                .andExpect(jsonPath("$[*].taskId", not(hasItem("t-147"))));
        getJson("/api/projects/p-web/test-results").andExpect(jsonPath("$[?(@.bugTaskId != null)]").isEmpty());
        actAs(MANAGER); // who sees bugs still gets them all
        getJson("/api/projects/p-web/git-links").andExpect(jsonPath("$[*].taskId", hasItem("t-127")));
        getJson("/api/projects/p-web/test-results").andExpect(jsonPath("$[?(@.bugTaskId != null)]").isNotEmpty());
        assertThat(count("select count(*) from tasks where project_id = 'p-web' and type = 'bug' and status <> 'done'"))
                .isPositive();
    }

    @Test
    void pickersLearnWhoseRoleCanBeGivenWork() throws Exception {
        actAs(MEMBER);
        getJson("/api/users").andExpect(jsonPath("$[?(@.id == 'u-1')].canWork", hasItem(true)))
                .andExpect(jsonPath("$[?(@.id == 'u-6')].canWork", hasItem(false)));
        change(m -> m.workspace().get("member").remove("projects.work_in_own")).andExpect(status().isOk());
        actAs(MANAGER);
        getJson("/api/users").andExpect(jsonPath("$[?(@.id == 'u-1')].canWork", hasItem(false)));
        getJson("/api/projects/p-web/members").andExpect(jsonPath("$[?(@.id == 'u-1')].canWork", hasItem(false)));
    }

    @Test
    void onlyManagersAndAdminsRemoveAProjectManagerThroughProjectSettingsToo() throws Exception {
        // Frontend Developers given the project's settings and members (Alex, in WEB, whose PM is Sofia).
        change(m -> m.projectRoles().get("frontend_developer").addAll(List.of("settings.manage_project",
                "projects.manage_members"))).andExpect(status().isOk());
        List<String> members = jdbc.queryForList(
                "select user_id from project_members where project_id = 'p-web' order by position", String.class);
        String withoutPm = JSON.writeValueAsString(Map.of("memberIds",
                members.stream().filter(id -> !id.equals(MANAGER)).toList()));
        actAs(MEMBER);
        patchJson("/api/projects/p-web", withoutPm).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail", containsString("Project Manager")));
        patchJson("/api/projects/p-web", JSON.writeValueAsString(Map.of("memberIds", members)))
                .andExpect(status().isOk()); // the same members: fine
        assertThat(count("select count(*) from project_members where project_id = 'p-web' and user_id = ?", MANAGER))
                .isEqualTo(1);
    }

    @Test
    void hidingTeamChatHidesItsHistoryAndMessages() throws Exception {
        change(m -> m.inProjects().get("member").remove("chat.view")).andExpect(status().isOk());
        actAs(MEMBER);
        getJson("/api/projects/p-web/channels").andExpect(status().isForbidden());
        getJson("/api/channels/c-web-general/messages").andExpect(status().isForbidden());
        postJson("/api/channels/c-web-general/messages", "{\"body\": \"hi\"}").andExpect(status().isForbidden());
        getJson("/api/tasks/t-142/messages").andExpect(status().isForbidden());
        getJson("/api/notifications").andExpect(jsonPath("$[*].type", everyItem(not("mention"))));
        // A mention of Alex now notifies nobody.
        actAs(MANAGER);
        postJson("/api/channels/c-web-general/messages", "{\"body\": \"@Alex Rivera please check\"}")
                .andExpect(status().isCreated());
        assertThat(count("select count(*) from notifications where user_id = 'u-1' and type = 'mention'"
                + " and excerpt like '%please check%'")).isZero();
    }

    @Test
    void releasesAndGitLinksFollowReleasesView() throws Exception {
        change(m -> m.inProjects().get("member").remove("releases.view")).andExpect(status().isOk());
        actAs(MEMBER);
        getJson("/api/projects/p-web/releases").andExpect(status().isForbidden());
        getJson("/api/projects/p-web/deployments").andExpect(status().isForbidden());
        getJson("/api/projects/p-web/git-links").andExpect(status().isForbidden());
        getJson("/api/tasks/t-142/git-links").andExpect(status().isForbidden());
    }

    @Test
    void anAdminWhoNoLongerSeesEveryProjectSeesTheirOwn() throws Exception {
        change(m -> m.workspace().get("admin").remove("projects.work_in_any")).andExpect(status().isOk());
        actAs(ADMIN); // Daniel is on WEB and PAY, not FLD
        getJson("/api/projects").andExpect(jsonPath("$[*].id", not(hasItem("p-fld"))))
                .andExpect(jsonPath("$[*].id", hasItem("p-web")));
        getJson("/api/projects/p-fld/tasks").andExpect(status().isForbidden());
        // He still manages people and permissions.
        getJson("/api/admin/users").andExpect(status().isOk());
        getJson("/api/admin/permissions").andExpect(status().isOk());
    }

    @Test
    void aViewerCanBeGivenWorkThroughTheMatrix() throws Exception {
        String task = "{\"title\": \"Viewer task\", \"type\": \"task\", \"status\": \"todo\", \"priority\": \"low\"}";
        actAs(VIEWER);
        postJson("/api/projects/p-web/tasks", task).andExpect(status().isForbidden());
        change(m -> {
            m.workspace().get("viewer").add("projects.work_in_own");
            m.inProjects().get("viewer").add("tasks.create");
        }).andExpect(status().isOk());
        actAs(VIEWER);
        postJson("/api/projects/p-web/tasks", task).andExpect(status().isCreated());
        getJson("/api/auth/session").andExpect(jsonPath("$.permissions", hasItem("projects.work_in_own")));
        patchJson("/api/tasks/t-142", "{\"title\": \"Not allowed\"}").andExpect(status().isForbidden()); // tasks.update: no
    }

    @Test
    void aRoleGivenPeopleManagementCantTouchAdminAccountsOrBecomeAdmin() throws Exception {
        change(m -> {
            m.workspace().get("manager").add("users.view");
            m.workspace().get("manager").add("users.manage");
        }).andExpect(status().isOk());
        actAs(MANAGER); // Sofia now manages people, but admin accounts stay the admins'
        patchJson("/api/admin/users/u-4", "{\"role\": \"admin\"}").andExpect(status().isForbidden());
        putJson("/api/admin/users/u-5/password", "{\"password\": \"Another-pass-2026\"}").andExpect(status().isForbidden());
        patchJson("/api/admin/users/u-5", "{\"role\": \"member\"}").andExpect(status().isForbidden());
        postJson("/api/admin/users", """
                {"name": "Shadow Admin", "email": "shadow@devflow.example", "role": "admin",
                 "password": "Another-pass-2026"}""").andExpect(status().isForbidden());
        // Everyone else is hers to manage now.
        patchJson("/api/admin/users/u-1", "{\"role\": \"viewer\"}").andExpect(status().isOk());
        assertThat(count("select count(*) from users where role = 'admin'")).isEqualTo(1);
        assertThat(count("select count(*) from users where id = 'u-4' and role = 'manager'")).isEqualTo(1);
    }

    @Test
    void aBugsDiscussionAndQaLinksNeedIssuesAndBugsToo() throws Exception {
        change(m -> m.inProjects().get("member").remove("bugs.view")).andExpect(status().isOk());
        // A mention of Alex in a bug's discussion (WEB-127): he can't see the bug, so no notification.
        actAs(MANAGER);
        postJson("/api/tasks/t-127/messages", "{\"body\": \"@Alex Rivera about this bug\"}").andExpect(status().isCreated());
        assertThat(count("select count(*) from notifications where user_id = 'u-1' and excerpt like '%about this bug%'"))
                .isZero();
        actAs(MEMBER);
        getJson("/api/tasks/t-127/messages").andExpect(status().isForbidden());
        getJson("/api/projects/p-web/discussions").andExpect(jsonPath("$[*].taskId", not(hasItem("t-127"))))
                .andExpect(jsonPath("$[*].taskId", not(hasItem("t-147"))));
        getJson("/api/tasks/t-127/git-links").andExpect(status().isForbidden());
        getJson("/api/projects/p-web/activity?limit=100").andExpect(jsonPath("$[*].target", not(hasItem("WEB-127"))));
        // Priya (QA Engineer) can't read a bug back by linking a failed test to it.
        actAs(QA);
        postJson("/api/test-cases/tc-301/results", """
                {"status": "failed", "notes": "Broken", "handoff": {"type": "link", "taskId": "t-127"}}""")
                .andExpect(status().isForbidden());
    }

    @Test
    void seeingTheProjectCantBeTakenFromARole() throws Exception {
        change(m -> m.inProjects().get("viewer").remove("projects.view")).andExpect(status().isOk())
                .andExpect(jsonPath("$.inProjects.viewer", hasItem("projects.view")));
        actAs(VIEWER);
        getJson("/api/projects").andExpect(jsonPath("$[*].id", hasItem("p-web")));
    }

    @Test
    void aChangeMadeFromAnOutdatedMatrixIsRefusedNotMerged() throws Exception {
        actAs(ADMIN);
        String version = JSON.readTree(getJson("/api/admin/permissions").andReturn().getResponse().getContentAsString())
                .get("version").asString();
        // Admin A saves from that version...
        Matrix first = matrix();
        first.projectRoles().get("ui_ux_designer").add("qa.create");
        actAs(ADMIN);
        putJson("/api/admin/permissions", withVersion(first, version)).andExpect(status().isOk())
                .andExpect(jsonPath("$.version", not(version)));
        // ...admin B, whose page still shows the old version, would undo it: refused.
        Matrix second = matrix();
        second.projectRoles().get("ui_ux_designer").remove("qa.create");
        second.projectRoles().get("backend_developer").add("qa.create");
        actAs(ADMIN);
        putJson("/api/admin/permissions", withVersion(second, version)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("Another admin changed")));
        assertThat(store.load().projectRole(com.devflow.project.ProjectRole.UI_UX_DESIGNER))
                .contains(ProjectPermission.CREATE_TESTS);
        assertThat(store.load().projectRole(com.devflow.project.ProjectRole.BACKEND_DEVELOPER))
                .doesNotContain(ProjectPermission.CREATE_TESTS);
    }

    @Test
    void savingReadsTheLatestMatrixNotTheTransactionsSnapshot() {
        RoleGrants changed = new RoleGrants(RoleGrants.defaults().workspace(), RoleGrants.defaults().inProjects(),
                withQaCreateFor(com.devflow.project.ProjectRole.UI_UX_DESIGNER), RoleGrants.defaults().noProjectRole());
        RoleGrants seen = new TransactionTemplate(transactions).execute(outer -> {
            store.load(); // this transaction's snapshot: the defaults
            new TransactionTemplate(transactions, requiresNew()).executeWithoutResult(inner -> store.save(changed));
            RoleGrants latest = store.lockAndLoad();
            outer.setRollbackOnly();
            return latest;
        });
        assertThat(seen).isEqualTo(changed);
    }

    @Test
    void aMatrixMissingARoleIsRefused() throws Exception {
        change(m -> m.workspace().remove("manager")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.permissions", containsString("“manager” is missing from workspace")));
        change(m -> m.projectRoles().remove("none")).andExpect(status().isBadRequest());
        assertThat(store.load()).isEqualTo(RoleGrants.defaults());
    }

    @Test
    void aLargeChangeIsAuditedInFullOverSeveralEntries() throws Exception {
        change(m -> {
            for (String role : List.of("admin", "manager", "member", "viewer")) {
                m.inProjects().get(role).remove("qa.view");
            }
            m.projectRoles().forEach((role, values) -> values.removeIf(key -> key.startsWith("qa.")));
        }).andExpect(status().isOk());
        List<String> summaries = jdbc.queryForList(
                "select summary from audit_log where action = 'permissions.changed' order by id", String.class);
        assertThat(summaries).hasSizeGreaterThan(1).allSatisfy(summary -> assertThat(summary.length()).isLessThanOrEqualTo(255));
        String all = String.join(" ", summaries);
        assertThat(all).contains("Admin in projects: −qa.view", "Viewer in projects: −qa.view", "QA Engineer:",
                "No project role:").doesNotContain("…");
    }

    private static String withVersion(Matrix matrix, String version) throws Exception {
        tools.jackson.databind.node.ObjectNode node = JSON.valueToTree(matrix);
        node.put("version", version);
        return JSON.writeValueAsString(node);
    }

    private static Map<com.devflow.project.ProjectRole, java.util.Set<ProjectPermission>> withQaCreateFor(
            com.devflow.project.ProjectRole role) {
        Map<com.devflow.project.ProjectRole, java.util.Set<ProjectPermission>> roles =
                new java.util.EnumMap<>(RoleGrants.defaults().projectRoles());
        java.util.Set<ProjectPermission> permissions = java.util.EnumSet.noneOf(ProjectPermission.class);
        permissions.addAll(roles.get(role));
        permissions.add(ProjectPermission.CREATE_TESTS);
        roles.put(role, permissions);
        return roles;
    }

    private static org.springframework.transaction.support.DefaultTransactionDefinition requiresNew() {
        return new org.springframework.transaction.support.DefaultTransactionDefinition(
                org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Test
    void sessionsGetTheMatrixsWorkspacePermissions() throws Exception {
        change(m -> m.workspace().get("manager").add("users.view")).andExpect(status().isOk());
        actAs(MANAGER);
        getJson("/api/auth/session").andExpect(jsonPath("$.permissions", hasItem("users.view")));
        getJson("/api/admin/users").andExpect(status().isOk());
        actAs(MEMBER);
        getJson("/api/admin/users").andExpect(status().isForbidden());
    }
}
