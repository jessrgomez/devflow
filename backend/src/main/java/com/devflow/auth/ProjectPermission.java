package com.devflow.auth;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/**
 * What someone may do inside one project. Calculated by {@link ProjectPermissions} from the
 * role permissions admins configure (RoleGrants); checked by {@link AccessPolicy}. The values are
 * sent to the frontend (GET /api/projects/permissions) so it can offer the same.
 *
 * Only features that exist have a key (there is no delete key: nothing can be deleted yet).
 *
 * Seeing the project (projects.view) means seeing its board and tasks, the core every module
 * builds on. The other modules have a view key of their own (bugs.view, qa.view, chat.view,
 * releases.view, meetings.view): without it the module is hidden and its data refused, and the
 * module's actions don't apply either (see {@link #requiredView()}).
 *
 * A read-only role (one that doesn't work in the project: viewers, by default) keeps only the view
 * keys and starting calls (see {@link #keptWhenReadOnly()}).
 *
 * Documented for later, not implemented:
 *   releases.approve_technical, releases.approve_qa, releases.approve_business (release approvals)
 */
public enum ProjectPermission {

    // ---------- Projects ----------
    /** See the project, its board and tasks (and be told about it in search and live updates). */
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
    /** See Issues & Bugs: the bug list and pages, attachments, and bugs on the board and in search. */
    VIEW_BUGS("bugs.view", "See Issues & Bugs"),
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
    /** See the QA Center: test cases, results and their evidence. */
    VIEW_QA("qa.view", "See the QA Center"),
    /** Write and edit test cases. */
    CREATE_TESTS("qa.create", "Write test cases"),
    /** Record test results (and hand failures over as bugs). */
    RUN_QA("qa.execute", "Run tests"),
    /** Pass a task's QA (In QA -> Done), never for work of your own. Fixes are verified with bugs.verify. */
    VERIFY_TASKS("qa.verify", "Pass QA on tasks"),

    // ---------- Chat ----------
    /** See Team Chat: the project's channels, ticket discussions and their history. */
    VIEW_CHAT("chat.view", "See Team Chat"),
    /** Post in the project's channels and ticket discussions. */
    CHAT("chat.send", "Post messages"),
    /** Add channels and change who is in a private channel (anyone can leave one). */
    MANAGE_CHANNELS("chat.manage_channels", "Manage channels"),

    // ---------- Releases ----------
    /** See Releases: releases, deployments and the Git links of tasks. */
    VIEW_RELEASES("releases.view", "See Releases"),
    /** Plan releases: create them and change their version, name, notes and date. */
    MANAGE_RELEASES("releases.manage", "Plan releases"),
    /** Record deployments of a release. */
    DEPLOY("releases.deploy", "Record deployments"),

    // ---------- Meetings ----------
    /** See Meetings: the project's call link and scheduled meetings, and join calls. */
    VIEW_MEETINGS("meetings.view", "See Meetings"),
    /** Start a call on the project's call link (announced in the project group). Viewers can, by default. */
    START_CALLS("meetings.start_call", "Start calls"),
    /** Schedule meetings, and edit or cancel the project's meetings. */
    MANAGE_MEETINGS("meetings.manage", "Schedule meetings"),
    /**
     * Take part in meetings: your own Daily Standup update and blockers, and proposing Bug Review
     * decisions (only in meetings you're invited to). Everyone who works in the project, by default.
     */
    PARTICIPATE_MEETINGS("meetings.participate", "Take part in meetings");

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
     * The module view key this action needs as well: no reporting a bug without seeing Issues &
     * Bugs, no posting without seeing Team Chat. Null for the project's own and the tasks' keys
     * (projects.view covers them) and for passing QA on a task, a step on the board.
     */
    public ProjectPermission requiredView() {
        return switch (this) {
            case CREATE_BUGS, UPDATE_BUGS, ASSIGN_BUGS, TRIAGE_BUGS, VERIFY_BUGS, CLOSE_BUGS, REOPEN_BUGS -> VIEW_BUGS;
            case CREATE_TESTS, RUN_QA -> VIEW_QA;
            case CHAT, MANAGE_CHANNELS -> VIEW_CHAT;
            case MANAGE_RELEASES, DEPLOY -> VIEW_RELEASES;
            case START_CALLS, MANAGE_MEETINGS, PARTICIPATE_MEETINGS -> VIEW_MEETINGS;
            default -> null;
        };
    }

    /** A module's view key (bugs.view...), not projects.view. */
    public boolean isModuleView() {
        return this == VIEW_BUGS || this == VIEW_QA || this == VIEW_CHAT || this == VIEW_RELEASES
                || this == VIEW_MEETINGS;
    }

    /**
     * What a read-only role keeps where it doesn't work (a viewer, by default): the view keys, and
     * starting a call, which changes nothing in the project (DevFlow announces it on their behalf).
     */
    public boolean keptWhenReadOnly() {
        return isView() || this == START_CALLS;
    }

    /** Seeing something: projects.view or a module's view key. */
    public boolean isView() {
        return this == VIEW || isModuleView();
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
