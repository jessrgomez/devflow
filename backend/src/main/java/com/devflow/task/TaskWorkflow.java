package com.devflow.task;

import static com.devflow.auth.ProjectPermission.ASSIGN_TASKS;
import static com.devflow.auth.ProjectPermission.REVIEW_TASKS;
import static com.devflow.auth.ProjectPermission.UPDATE_TASKS;
import static com.devflow.auth.ProjectPermission.VERIFY_TASKS;

import com.devflow.auth.ProjectPermission;
import com.devflow.auth.ProjectPermissions;
import java.util.List;
import java.util.Set;

/**
 * Who may move a task (story, task) between the existing board statuses, so the development
 * flow is followed (pure rules, no database; bugs have their own BugWorkflow):
 *
 *   To do -> In progress -> In review -> In QA -> Done
 *   PM / BA creates   the developer        technical       QA testing,   verified and
 *   lead assigns      implements           review          then closure  closed
 *
 *   start, send to review   (To do -> In progress -> In review): the implementer (assignee, or anyone
 *                           who worked on it), anyone starting unassigned work, or a lead (tasks.assign)
 *   pass review             (In review -> In QA): tasks.review (Team Lead, Tech Lead), never someone
 *                           who worked on the task
 *   pass QA                 (In QA -> Done): qa.verify (QA Engineers, Team Lead, Tech Lead), never
 *                           someone who worked on the task or passed its review
 *   send back               (to an earlier status): whoever may pass the stage it is in (reviewer, QA),
 *                           the implementer, or a lead; reopening a done task: qa.verify or a lead
 *
 * Forward moves go one step at a time: skipping review or QA would skip an approval. Approvals are
 * never granted by the workspace role alone (an admin reviews only as the project's lead), and a
 * restriction switches the owner paths off too (ProjectPermissions.Result#hasOrOwns). Release
 * approvals and deployment are the release's own steps (ReleaseService), not task statuses.
 * Mirrored for the UI in src/utils/taskWorkflow.js.
 */
public final class TaskWorkflow {

    public static final List<String> ORDER = List.of(TaskMeta.TODO, "in_progress", "in_review", "qa", TaskMeta.DONE);

    private static final String IN_REVIEW = "in_review";
    private static final String QA = "qa";

    /** The signed-in user and their permissions in the task's project. */
    public record Actor(String userId, ProjectPermissions.Result access) {
    }

    /**
     * @param workedOnIds who sent the task to review (from its history): like the assignee, they
     *                    can't approve it
     * @param reviewerIds who passed its technical review: QA is someone else again
     */
    public record TaskState(String status, String assigneeId, Set<String> workedOnIds, Set<String> reviewerIds) {

        public TaskState(String status, String assigneeId, Set<String> workedOnIds) {
            this(status, assigneeId, workedOnIds, Set.of());
        }
    }

    private TaskWorkflow() {
    }

    /** Why this person can't move the task to {@code to}, or null if they can. */
    public static String denial(String to, Actor actor, TaskState task) {
        int from = ORDER.indexOf(task.status());
        int target = ORDER.indexOf(to);
        if (from < 0 || target < 0 || from == target) {
            return null; // not a status move (validated elsewhere)
        }
        ProjectPermissions.Result access = actor.access();
        boolean implementer = actor.userId().equals(task.assigneeId()) || task.workedOnIds().contains(actor.userId());
        boolean startsUnassigned = task.assigneeId() == null && TaskMeta.TODO.equals(task.status());
        boolean drives = access.hasOrOwns(ASSIGN_TASKS, implementer || startsUnassigned, UPDATE_TASKS);

        if (target > from + 1) {
            return "Move it one step at a time: " + TaskMeta.STATUS_LABELS.get(ORDER.get(from + 1))
                    + " comes next, so review and QA aren’t skipped.";
        }
        if (target == from + 1) {
            return switch (to) {
                case QA -> approval(access, REVIEW_TASKS, implementer,
                        "Only the project’s Team Lead or Tech Lead can pass the technical review.");
                case TaskMeta.DONE -> task.reviewerIds().contains(actor.userId()) && !implementer
                        ? "You passed this task’s review, so someone else has to pass QA."
                        : approval(access, VERIFY_TASKS, implementer,
                                "Only the project’s QA Engineers, Team Lead or Tech Lead can pass QA.");
                default -> drives ? null : "Only the assignee or a lead can move this task forward.";
            };
        }
        // Back to an earlier status: changes requested, QA failed, work paused or reopened.
        boolean mayPassStage = switch (task.status()) {
            case IN_REVIEW -> access.has(REVIEW_TASKS);
            case QA, TaskMeta.DONE -> access.has(VERIFY_TASKS);
            default -> false;
        };
        if (TaskMeta.DONE.equals(task.status())) {
            return mayPassStage || access.has(ASSIGN_TASKS) ? null
                    : "Only QA or a lead can reopen a done task.";
        }
        return mayPassStage || drives ? null : "Only the assignee, a lead or the stage’s reviewer can send this task back.";
    }

    /** The statuses this person may move the task to now, in board order. */
    public static List<String> available(Actor actor, TaskState task) {
        return ORDER.stream().filter(status -> !status.equals(task.status()) && denial(status, actor, task) == null)
                .toList();
    }

    private static String approval(ProjectPermissions.Result access, ProjectPermission permission, boolean implementer,
            String message) {
        if (implementer) {
            return "You worked on this task, so someone else has to approve this step.";
        }
        if (access.has(permission)) {
            return null;
        }
        return access.granted().contains(permission) && access.isRestricted(permission)
                ? "“" + permission.label() + "” is turned off for you in this project. Ask its Project Manager or Team"
                        + " Lead if you need it."
                : message;
    }
}
