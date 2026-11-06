package com.devflow.task;

import static org.assertj.core.api.Assertions.assertThat;

import com.devflow.auth.ProjectPermission;
import com.devflow.auth.ProjectPermissions;
import com.devflow.auth.ProjectPermissions.Membership;
import com.devflow.auth.Role;
import com.devflow.project.ProjectRole;
import com.devflow.task.TaskWorkflow.Actor;
import com.devflow.task.TaskWorkflow.TaskState;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The development flow on the task board: who moves a task between the existing statuses. */
class TaskWorkflowTest {

    private static Actor as(String userId, Role role, ProjectRole projectRole, ProjectPermission... restricted) {
        return new Actor(userId, ProjectPermissions.calculate(com.devflow.auth.RoleGrants.defaults(), role, Membership.of(projectRole, Set.of(restricted))));
    }

    private static final Actor DEVELOPER = as("u-1", Role.MEMBER, ProjectRole.FRONTEND_DEVELOPER);
    private static final Actor OTHER_DEVELOPER = as("u-3", Role.MEMBER, ProjectRole.BACKEND_DEVELOPER);
    private static final Actor TECH_LEAD = as("u-5", Role.MEMBER, ProjectRole.TECH_LEAD);
    private static final Actor QA = as("u-2", Role.MEMBER, ProjectRole.QA_ENGINEER);
    private static final Actor PM = as("u-4", Role.MEMBER, ProjectRole.PROJECT_MANAGER);
    /** An admin with no project role in this project: assigns, but approves nothing. */
    private static final Actor ADMIN = new Actor("u-9", ProjectPermissions.calculate(com.devflow.auth.RoleGrants.defaults(), Role.ADMIN, Membership.none()));

    private static TaskState task(String status, String assigneeId, String... workedOn) {
        return new TaskState(status, assigneeId, Set.of(workedOn));
    }

    @Test
    void theDeveloperImplementsAndSendsToReview() {
        assertThat(TaskWorkflow.denial("in_progress", DEVELOPER, task("todo", "u-1"))).isNull();
        assertThat(TaskWorkflow.denial("in_review", DEVELOPER, task("in_progress", "u-1"))).isNull();
        // Someone else's task: only its assignee or a lead moves it on.
        assertThat(TaskWorkflow.denial("in_progress", OTHER_DEVELOPER, task("todo", "u-1")))
                .isEqualTo("Only the assignee or a lead can move this task forward.");
        assertThat(TaskWorkflow.denial("in_progress", PM, task("todo", "u-1"))).isNull();
        // Unassigned work can be picked up.
        assertThat(TaskWorkflow.denial("in_progress", OTHER_DEVELOPER, task("todo", null))).isNull();
    }

    @Test
    void reviewAndQaAreApprovedBySomeoneElse() {
        assertThat(TaskWorkflow.denial("qa", DEVELOPER, task("in_review", "u-1")))
                .isEqualTo("You worked on this task, so someone else has to approve this step.");
        assertThat(TaskWorkflow.denial("qa", OTHER_DEVELOPER, task("in_review", "u-1")))
                .isEqualTo("Only the project’s Team Lead or Tech Lead can pass the technical review.");
        assertThat(TaskWorkflow.denial("qa", TECH_LEAD, task("in_review", "u-1"))).isNull();
        // Whoever moved it along can't approve it, even after giving the task to someone else.
        assertThat(TaskWorkflow.denial("qa", TECH_LEAD, task("in_review", "u-1", "u-5"))).isNotNull();

        assertThat(TaskWorkflow.denial(TaskMeta.DONE, QA, task("qa", "u-1"))).isNull();
        assertThat(TaskWorkflow.denial(TaskMeta.DONE, PM, task("qa", "u-1")))
                .isEqualTo("Only the project’s QA Engineers, Team Lead or Tech Lead can pass QA.");
    }

    @Test
    void adminsGetNoApprovalsFromTheirWorkspaceRole() {
        assertThat(TaskWorkflow.denial("in_progress", ADMIN, task("todo", "u-1"))).isNull(); // a lead's move
        assertThat(TaskWorkflow.denial("qa", ADMIN, task("in_review", "u-1"))).isNotNull();
        assertThat(TaskWorkflow.denial(TaskMeta.DONE, ADMIN, task("qa", "u-1"))).isNotNull();
    }

    @Test
    void forwardMovesGoOneStepAtATime() {
        assertThat(TaskWorkflow.denial(TaskMeta.DONE, TECH_LEAD, task("in_progress", "u-1")))
                .isEqualTo("Move it one step at a time: In review comes next, so review and QA aren’t skipped.");
        assertThat(TaskWorkflow.denial("qa", PM, task("todo", null))).isNotNull();
    }

    @Test
    void workGoesBackForChangesOrAFailedQa() {
        assertThat(TaskWorkflow.denial("in_progress", TECH_LEAD, task("in_review", "u-1"))).isNull(); // changes
        assertThat(TaskWorkflow.denial("in_progress", QA, task("qa", "u-1"))).isNull(); // QA failed
        assertThat(TaskWorkflow.denial("in_progress", DEVELOPER, task("qa", "u-1"))).isNull(); // pulled back
        assertThat(TaskWorkflow.denial("in_progress", OTHER_DEVELOPER, task("qa", "u-1"))).isNotNull();
        assertThat(TaskWorkflow.denial("qa", QA, task(TaskMeta.DONE, "u-1"))).isNull(); // reopened
        assertThat(TaskWorkflow.denial("qa", DEVELOPER, task(TaskMeta.DONE, "u-1")))
                .isEqualTo("Only QA or a lead can reopen a done task.");
    }

    @Test
    void restrictionsSwitchApprovalsAndOwnershipOff() {
        Actor leadWhoCantReview = as("u-5", Role.MEMBER, ProjectRole.TECH_LEAD, ProjectPermission.REVIEW_TASKS);
        assertThat(TaskWorkflow.denial("qa", leadWhoCantReview, task("in_review", "u-1")))
                .startsWith("“Review tasks” is turned off for you");
        Actor developerWhoCantEdit = as("u-1", Role.MEMBER, ProjectRole.FRONTEND_DEVELOPER,
                ProjectPermission.UPDATE_TASKS);
        assertThat(TaskWorkflow.denial("in_review", developerWhoCantEdit, task("in_progress", "u-1"))).isNotNull();
    }

    @Test
    void availableListsTheStatusesInBoardOrder() {
        assertThat(TaskWorkflow.available(DEVELOPER, task("in_progress", "u-1"))).containsExactly("todo", "in_review");
        assertThat(TaskWorkflow.available(QA, task("qa", "u-1"))).containsExactly("todo", "in_progress", "in_review",
                TaskMeta.DONE);
        assertThat(TaskWorkflow.available(OTHER_DEVELOPER, task("in_review", "u-1"))).isEmpty();
    }
}
