package com.devflow.auth;

/**
 * What someone may do inside one project. Calculated by {@link ProjectPermissions} from their
 * workspace role, whether they're a member and their project role; checked by {@link AccessPolicy}.
 * The values are sent to the frontend (GET /api/projects/permissions) so it can offer the same.
 *
 * Only features that exist have a key. Documented for later, not implemented: release approvals
 * (releases.approve_technical, releases.approve_qa, releases.approve_business), project settings.
 */
public enum ProjectPermission {

    /** See the project and everything in it (boards, bugs, tests, chat, releases, search results). */
    VIEW("projects.view"),
    /** Add and remove members and change their project roles. */
    MANAGE_MEMBERS("projects.manage_members"),
    /** Create and edit tasks and bugs, move tasks on the board. */
    EDIT_TASKS("tasks.update"),
    /** Assign work to someone else (anyone can assign work to themselves). */
    ASSIGN_TASKS("tasks.assign"),
    /** Triage bugs and start or send fixes for someone else. */
    TRIAGE_BUGS("bugs.triage"),
    /** Take a fix into QA testing and verify it (never the fix's own assignee). */
    VERIFY_BUGS("bugs.verify"),
    /** Close verified bugs (their reporter can too). */
    CLOSE_BUGS("bugs.close"),
    /** Write test cases and record test results. */
    RUN_QA("qa.execute"),
    /** Post in the project's channels and ticket discussions, and add channels. */
    CHAT("chat.send"),
    /** Plan releases and record deployments. */
    MANAGE_RELEASES("releases.manage");

    private final String value;

    ProjectPermission(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }
}
