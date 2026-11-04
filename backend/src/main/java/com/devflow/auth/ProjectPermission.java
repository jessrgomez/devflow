package com.devflow.auth;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/**
 * What someone may do inside one project. Calculated by {@link ProjectPermissions}; checked by
 * {@link AccessPolicy}. The values are sent to the frontend (GET /api/projects/permissions) so it
 * can offer the same.
 *
 * Only features that exist have a key. Seeing a project means seeing every module of it (its
 * board, bugs, tests, chat and releases), so there is one view key, projects.view, rather than
 * tasks.view, bugs.view, qa.view, chat.view and releases.view.
 *
 * Documented for later, not implemented:
 *   releases.approve_technical, releases.approve_qa, releases.approve_business (release approvals)
 */
public enum ProjectPermission {

    // ---------- Projects ----------
    /** See the project and everything in it (boards, bugs, tests, chat, releases, search results). */
    VIEW("projects.view", "See the project"),
    /** Change the project's name, description and color. */
    UPDATE_PROJECT("projects.update", "Edit the project"),
    /** Add and remove members, change their project roles and restrictions. */
    MANAGE_MEMBERS("projects.manage_members", "Manage members"),
    /** Change the project's settings in Settings: its name, description and color. */
    MANAGE_PROJECT_SETTINGS("settings.manage_project", "Edit project settings"),

    // ---------- Tasks ----------
    /** Add tasks (stories, features, chores). */
    CREATE_TASKS("tasks.create", "Create tasks"),
    /** Edit tasks and move them on the board. */
    UPDATE_TASKS("tasks.update", "Edit tasks"),
    /** Give a task to someone else, or take it from them (anyone can take work themselves). */
    ASSIGN_TASKS("tasks.assign", "Assign tasks"),
    /** Pass a task's technical review (In review -> In QA), never for work of your own. */
    REVIEW_TASKS("tasks.review", "Review tasks"),

    // ---------- Bugs ----------
    /** Report bugs. */
    CREATE_BUGS("bugs.create", "Report bugs"),
    /** Edit bugs, add attachments and send failed fixes back. */
    UPDATE_BUGS("bugs.update", "Edit bugs"),
    /** Give a bug to someone else, or take it from them (anyone can take a bug themselves). */
    ASSIGN_BUGS("bugs.assign", "Assign bugs"),
    /** Triage bugs and start or send fixes for someone else. */
    TRIAGE_BUGS("bugs.triage", "Triage bugs"),
    /** Take a fix into QA testing and verify it (never someone who worked on the fix). */
    VERIFY_BUGS("bugs.verify", "Verify fixes"),
    /** Close verified bugs (their reporter can too). */
    CLOSE_BUGS("bugs.close", "Close bugs"),
    /** Reopen verified or recently closed bugs. */
    REOPEN_BUGS("bugs.reopen", "Reopen bugs"),

    // ---------- QA ----------
    /** Write and edit test cases. */
    CREATE_TESTS("qa.create", "Write test cases"),
    /** Record test results (and hand failures over as bugs). */
    RUN_QA("qa.execute", "Run tests"),
    /** Pass a task's QA (In QA -> Done), never for work of your own. Fixes are verified with bugs.verify. */
    VERIFY_TASKS("qa.verify", "Pass QA on tasks"),

    // ---------- Chat ----------
    /** Post in the project's channels and ticket discussions. */
    CHAT("chat.send", "Post messages"),
    /** Add channels and change who is in a private channel (anyone can leave one). */
    MANAGE_CHANNELS("chat.manage_channels", "Manage channels"),

    // ---------- Releases ----------
    /** Plan releases: create them and change their version, name, notes and date. */
    MANAGE_RELEASES("releases.manage", "Plan releases"),
    /** Record deployments of a release. */
    DEPLOY("releases.deploy", "Record deployments");

    private final String value;
    private final String label;

    ProjectPermission(String value, String label) {
        this.value = value;
        this.label = label;
    }

    public String value() {
        return value;
    }

    /** For messages: "Assign tasks". */
    public String label() {
        return label;
    }

    /**
     * What a restriction on a membership can take away: everything but seeing the project
     * (to stop that, take the person off the project).
     */
    public boolean isRestrictable() {
        return this != VIEW;
    }

    public static Set<ProjectPermission> restrictable() {
        EnumSet<ProjectPermission> all = EnumSet.allOf(ProjectPermission.class);
        all.remove(VIEW);
        return all;
    }

    public static Optional<ProjectPermission> fromValue(String value) {
        return Arrays.stream(values()).filter(permission -> permission.value.equals(value)).findFirst();
    }
}
