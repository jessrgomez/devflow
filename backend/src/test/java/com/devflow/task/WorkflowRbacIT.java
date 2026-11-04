package com.devflow.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.Test;

/**
 * The existing workflows with RBAC (Phase 8): the development flow on the task board, the bug
 * flow, and accounts whose global state wins over any project role.
 */
class WorkflowRbacIT extends ApiIntegrationTest {

    private static final String PRIYA = "u-2"; // QA Engineer in WEB
    private static final String MARCUS = "u-3"; // Backend Developer in WEB
    private static final String DANIEL = "u-5"; // admin, Tech Lead in WEB

    private String statusOf(String taskId) {
        return jdbc.queryForObject("select status from tasks where id = ?", String.class, taskId);
    }

    @Test
    void aStoryGoesThroughImplementationReviewAndQa() throws Exception {
        // WEB-142: Alex implements it (In progress, assigned to him).
        patchJson("/api/tasks/t-142", "{\"status\": \"in_review\"}").andExpect(status().isOk());
        patchJson("/api/tasks/t-142", "{\"status\": \"qa\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("You worked on this task, so someone else has to approve this step."));

        actAs(MARCUS); // another developer can't approve it either
        patchJson("/api/tasks/t-142", "{\"status\": \"qa\"}").andExpect(status().isForbidden());

        actAs(DANIEL); // the Tech Lead passes the review
        patchJson("/api/tasks/t-142", "{\"status\": \"qa\"}").andExpect(status().isOk());
        patchJson("/api/tasks/t-142", "{\"status\": \"done\"}") // the reviewer doesn't pass QA too
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("You passed this task’s review, so someone else has to pass QA."));

        actAs(PRIYA); // QA passes it
        patchJson("/api/tasks/t-142", "{\"status\": \"done\"}").andExpect(status().isOk());
        assertThat(statusOf("t-142")).isEqualTo("done");
    }

    @Test
    void sendingWorkBackDoesntStopTheReviewerFromReviewingAgain() throws Exception {
        patchJson("/api/tasks/t-142", "{\"status\": \"in_review\"}").andExpect(status().isOk());
        actAs(DANIEL);
        patchJson("/api/tasks/t-142", "{\"status\": \"in_progress\"}").andExpect(status().isOk()); // changes requested
        actAs(MEMBER);
        patchJson("/api/tasks/t-142", "{\"status\": \"in_review\"}").andExpect(status().isOk());
        actAs(DANIEL);
        patchJson("/api/tasks/t-142", "{\"status\": \"qa\"}").andExpect(status().isOk());
        actAs(PRIYA);
        patchJson("/api/tasks/t-142", "{\"status\": \"in_review\"}").andExpect(status().isOk()); // back to review
        actAs(DANIEL);
        patchJson("/api/tasks/t-142", "{\"status\": \"qa\"}").andExpect(status().isOk());
        actAs(PRIYA); // QA sent it back once: still the one to pass it
        patchJson("/api/tasks/t-142", "{\"status\": \"done\"}").andExpect(status().isOk());
    }

    @Test
    void reviewAndQaCanSendWorkBackButNobodySkipsThem() throws Exception {
        actAs(DANIEL);
        patchJson("/api/tasks/t-138", "{\"status\": \"in_progress\"}").andExpect(status().isOk()); // changes requested
        actAs(PRIYA);
        patchJson("/api/tasks/t-133", "{\"status\": \"in_progress\"}").andExpect(status().isOk()); // QA failed

        actAs(MANAGER); // Sofia, the PM: assigns and plans, but doesn't skip review or QA
        patchJson("/api/tasks/t-150", "{\"status\": \"done\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail")
                        .value("Move it one step at a time: In progress comes next, so review and QA aren’t skipped."));
        patchJson("/api/tasks/t-144", "{\"status\": \"qa\"}").andExpect(status().isForbidden());
        assertThat(statusOf("t-150")).isEqualTo("todo");

        // New work starts before review and QA.
        postJson("/api/projects/p-web/tasks", """
                {"title": "Straight to done", "type": "task", "status": "done", "priority": "low"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.status").value("New tasks start in To do or In progress, then go through review and QA."));
    }

    @Test
    void anAdminApprovesNothingWithoutTheProjectRoleForIt() throws Exception {
        jdbc.update("update project_members set project_role = null where project_id = 'p-web' and user_id = 'u-5'");
        actAs(DANIEL);
        patchJson("/api/tasks/t-144", "{\"status\": \"qa\"}").andExpect(status().isForbidden()); // assigned to him anyway
        patchJson("/api/tasks/t-138", "{\"status\": \"qa\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Only the project’s Team Lead or Tech Lead can pass the technical review."));
        patchJson("/api/tasks/t-136", "{\"status\": \"done\"}").andExpect(status().isForbidden());
    }

    @Test
    void aFailedFixGoesBackByQaOrItsOwnDeveloper() throws Exception {
        // WEB-147: Marcus is fixing it; he sends it to QA.
        actAs(MARCUS);
        postJson("/api/bugs/WEB-147/transitions", "{\"action\": \"submit_for_qa\", \"note\": \"Fixed the rounding.\"}")
                .andExpect(status().isOk());
        actAs(MEMBER); // Alex, a developer who isn't on the fix
        postJson("/api/bugs/WEB-147/transitions", "{\"action\": \"fail_qa\", \"note\": \"Still broken.\"}")
                .andExpect(status().isForbidden());
        actAs(PRIYA);
        postJson("/api/bugs/WEB-147/transitions", "{\"action\": \"fail_qa\", \"note\": \"Still rounds down.\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("in_progress"));
    }

    @Test
    void aDeactivatedAccountTakesNoNewWorkWhateverItsProjectRole() throws Exception {
        jdbc.update("update users set active = false, deactivated_at = utc_timestamp(3) where id = 'u-3'");
        actAs(MANAGER);
        patchJson("/api/tasks/t-150", "{\"assigneeId\": \"u-3\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.assigneeId")
                        .value("Marcus Chen’s account is deactivated, so they can’t take new work. Choose someone else."));
        // A viewer's project role (Hana is UI/UX Designer) doesn't make them assignable either.
        patchJson("/api/tasks/t-150", "{\"assigneeId\": \"u-6\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.assigneeId")
                        .value("Hana Kim’s workspace role (viewer) is read-only, so they can’t take work. Choose someone else."));
        // Work they already have keeps them, and they stay on the project with their role.
        patchJson("/api/tasks/t-133", "{\"priority\": \"high\"}").andExpect(status().isOk());
        assertThat(count("select count(*) from tasks where id = 't-133' and assignee_id = 'u-3'")).isEqualTo(1);

        // Not added to a project or a private channel while deactivated.
        putJson("/api/projects/p-fld/members", """
                {"members": [{"userId": "u-4", "projectRole": "project_manager"}, {"userId": "u-1"}, {"userId": "u-6"},
                  {"userId": "u-3", "projectRole": "tech_lead"}]}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['members.3.userId']")
                        .value("Marcus Chen’s account is deactivated. Reactivate it before adding them to a project."));
        putJson("/api/channels/c-web-leads/members", "{\"memberIds\": [\"u-4\", \"u-5\", \"u-3\"]}")
                .andExpect(status().isBadRequest());

        // Nor notified through a mention.
        postJson("/api/channels/c-web-general/messages", "{\"body\": \"@Marcus Chen can you check this?\"}")
                .andExpect(status().isCreated());
        assertThat(count("select count(*) from notifications where user_id = 'u-3' and type = 'mention'")).isZero();
    }
}
