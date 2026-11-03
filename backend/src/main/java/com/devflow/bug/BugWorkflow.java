package com.devflow.bug;

import static com.devflow.bug.BugMeta.CLOSED;
import static com.devflow.bug.BugMeta.IN_PROGRESS;
import static com.devflow.bug.BugMeta.OPEN;
import static com.devflow.bug.BugMeta.QA_TESTING;
import static com.devflow.bug.BugMeta.READY_FOR_QA;
import static com.devflow.bug.BugMeta.TRIAGED;
import static com.devflow.bug.BugMeta.VERIFIED;

import com.devflow.auth.ProjectPermission;
import com.devflow.auth.ProjectPermissions;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * The bug workflow (pure rules, no database):
 *
 *   OPEN -triage-> TRIAGED -start-> IN PROGRESS -submit_for_qa-> READY FOR QA -start_qa-> QA TESTING
 *   QA TESTING -pass_qa-> VERIFIED -close-> CLOSED
 *   READY FOR QA / QA TESTING -fail_qa-> IN PROGRESS
 *   VERIFIED / CLOSED -reopen-> OPEN (a closed bug for up to 90 days)
 *
 * Who may do what (effective permissions in the bug's project, see ProjectPermissions; the
 * owner paths need bugs.update and are off when the permission is restricted for the person):
 *   triage                bugs.triage: the Project Manager, Team Lead or Tech Lead, managers, admins
 *   start, submit_for_qa  bugs.triage, or the assignee
 *   start_qa, pass_qa     bugs.verify: QA Engineers, the Team Lead or Tech Lead, and never someone
 *                         who worked on the fix (the assignee, or anyone who started the work or sent
 *                         a fix to QA, even if the bug was reassigned since), so a fix is always tested
 *                         by someone else. Admins and managers only with one of those project roles:
 *                         no bypass.
 *   close                 bugs.close, or the bug's reporter
 *   fail_qa               bugs.verify (QA sends the fix back), or the assignee pulling their own fix back
 *   reopen                bugs.reopen
 * Viewers and people outside the project can do none of it (checked by AccessPolicy first).
 * The frontend offers only the actions the API lists as available (BugService), and the API
 * checks again when one is taken.
 */
public final class BugWorkflow {

    public static final int NOTE_MAX = 1000;
    public static final int REOPEN_DAYS = 90;

    public enum Action {
        TRIAGE("triage", "triaged the bug", "triage it", List.of(OPEN), TRIAGED),
        START("start", "started work", "start work on it", List.of(TRIAGED), IN_PROGRESS),
        SUBMIT_FOR_QA("submit_for_qa", "marked the fix ready for QA", "send it to QA", List.of(IN_PROGRESS),
                READY_FOR_QA),
        START_QA("start_qa", "started QA testing", "start testing it", List.of(READY_FOR_QA), QA_TESTING),
        PASS_QA("pass_qa", "verified the fix", "verify it", List.of(QA_TESTING), VERIFIED),
        FAIL_QA("fail_qa", "failed QA", "fail it", List.of(READY_FOR_QA, QA_TESTING), IN_PROGRESS),
        CLOSE("close", "closed the bug", "close it", List.of(VERIFIED), CLOSED),
        REOPEN("reopen", "reopened the bug", "reopen it", List.of(VERIFIED, CLOSED), OPEN);

        private final String value;
        private final String summary;
        private final String verb;
        private final List<String> from;
        private final String to;

        Action(String value, String summary, String verb, List<String> from, String to) {
            this.value = value;
            this.summary = summary;
            this.verb = verb;
            this.from = from;
            this.to = to;
        }

        public String value() {
            return value;
        }

        /** For the history: "Marcus verified the fix". */
        public String summary() {
            return summary;
        }

        public List<String> from() {
            return from;
        }

        public String to() {
            return to;
        }

        public static Optional<Action> fromValue(String value) {
            return Arrays.stream(values()).filter(action -> action.value.equals(value)).findFirst();
        }
    }

    /** The signed-in user, already known to work in the bug's project, with their permissions there. */
    public record Actor(String userId, ProjectPermissions.Result access) {

        /** Someone with exactly these permissions and no restrictions. */
        public Actor(String userId, Set<ProjectPermission> permissions) {
            this(userId, new ProjectPermissions.Result(Set.copyOf(permissions), Set.of()));
        }

        boolean can(ProjectPermission permission) {
            return access.has(permission);
        }

        /** Ownership: the assignee or reporter, with bugs.update and the permission not restricted. */
        boolean canOrOwns(ProjectPermission permission, boolean isOwner) {
            return access.hasOrOwns(permission, isOwner, ProjectPermission.UPDATE_BUGS);
        }

        /** The message for someone without the permission: restricted for them, or {@code message}. */
        String why(ProjectPermission permission, String message) {
            return access.granted().contains(permission) && access.isRestricted(permission)
                    ? "“" + permission.label() + "” is turned off for you in this project. Ask its Project Manager"
                            + " or Team Lead if you need it."
                    : message;
        }
    }

    /**
     * @param fixerIds who started work on the bug or sent a fix to QA, from its history: like the
     *                 assignee, they can't test its fixes
     */
    public record BugState(String status, String assigneeId, String reporterId, Instant closedAt,
            Set<String> fixerIds) {

        public BugState(String status, String assigneeId, String reporterId, Instant closedAt) {
            this(status, assigneeId, reporterId, closedAt, Set.of());
        }
    }

    private BugWorkflow() {
    }

    /**
     * Why an action can't be taken. STATE: the bug isn't at a step where it applies (409);
     * MISSING_INFO: something has to be filled in first (400); NOT_ALLOWED: not this person (403).
     */
    public record Denial(Kind kind, String message) {

        public enum Kind { STATE, MISSING_INFO, NOT_ALLOWED }

        static Denial state(String message) {
            return new Denial(Kind.STATE, message);
        }

        static Denial notAllowed(String message) {
            return new Denial(Kind.NOT_ALLOWED, message);
        }
    }

    /** Why this person can't take the action now (the message is shown to them), or null if they can. */
    public static Denial denial(Action action, Actor actor, BugState bug, Instant now) {
        if (!action.from.contains(bug.status())) {
            return Denial.state("This bug is " + BugMeta.STATUS_LABELS.get(bug.status()).toLowerCase(Locale.ROOT)
                    + " now, so you can’t " + action.verb + ".");
        }
        boolean isAssignee = actor.userId().equals(bug.assigneeId());
        boolean workedOnFix = isAssignee || bug.fixerIds().contains(actor.userId());
        return switch (action) {
            case TRIAGE -> actor.can(ProjectPermission.TRIAGE_BUGS) ? null : Denial.notAllowed(actor.why(
                    ProjectPermission.TRIAGE_BUGS,
                    "Only the project’s Project Manager, Team Lead or Tech Lead, managers and admins can triage bugs."));
            case START -> {
                if (bug.assigneeId() == null) {
                    yield new Denial(Denial.Kind.MISSING_INFO, "Assign someone to this bug before starting work.");
                }
                yield actor.canOrOwns(ProjectPermission.TRIAGE_BUGS, isAssignee) ? null
                        : Denial.notAllowed(actor.why(ProjectPermission.TRIAGE_BUGS,
                                "Only the assignee or a lead can start work on this bug."));
            }
            case SUBMIT_FOR_QA -> actor.canOrOwns(ProjectPermission.TRIAGE_BUGS, isAssignee) ? null
                    : Denial.notAllowed(actor.why(ProjectPermission.TRIAGE_BUGS,
                            "Only the assignee or a lead can send this fix to QA."));
            case START_QA, PASS_QA -> {
                if (workedOnFix) {
                    yield Denial.notAllowed("You worked on this fix, so someone else has to test it.");
                }
                yield actor.can(ProjectPermission.VERIFY_BUGS) ? null : Denial.notAllowed(actor.why(
                        ProjectPermission.VERIFY_BUGS,
                        "Only the project’s QA Engineers, Team Lead or Tech Lead can test and verify fixes."));
            }
            case CLOSE -> actor.canOrOwns(ProjectPermission.CLOSE_BUGS, actor.userId().equals(bug.reporterId()))
                    ? null
                    : Denial.notAllowed(actor.why(ProjectPermission.CLOSE_BUGS,
                            "Only the reporter or a lead can close this bug."));
            case REOPEN -> {
                if (CLOSED.equals(bug.status()) && bug.closedAt() != null
                        && Duration.between(bug.closedAt(), now).toDays() >= REOPEN_DAYS) {
                    yield Denial.state("This bug was closed more than " + REOPEN_DAYS
                            + " days ago. Report a new bug and mention this one instead.");
                }
                yield actor.can(ProjectPermission.REOPEN_BUGS) ? null : Denial.notAllowed(actor.why(
                        ProjectPermission.REOPEN_BUGS, "You can’t reopen bugs in this project."));
            }
            case FAIL_QA -> actor.canOrOwns(ProjectPermission.VERIFY_BUGS, isAssignee) ? null
                    : Denial.notAllowed(actor.why(ProjectPermission.VERIFY_BUGS,
                            "Only QA, the project’s Team Lead or Tech Lead, or the assignee can send this fix back."));
        };
    }

    /** What's wrong with the note for this action, or null. Some steps need one, so the history explains them. */
    public static String noteProblem(Action action, String note) {
        if (note.length() > NOTE_MAX) {
            return "Keep the note under " + NOTE_MAX + " characters (now " + note.length() + ").";
        }
        if (!note.isEmpty()) {
            return null;
        }
        return switch (action) {
            case SUBMIT_FOR_QA -> "Describe the fix, so QA knows what to test.";
            case PASS_QA -> "Describe how you verified the fix.";
            case FAIL_QA -> "Describe what still fails.";
            case REOPEN -> "Explain why the bug is back.";
            default -> null;
        };
    }

    /** The actions this person can take now, in workflow order. */
    public static List<String> available(Actor actor, BugState bug, Instant now) {
        return Arrays.stream(Action.values())
                .filter(action -> denial(action, actor, bug, now) == null)
                .map(Action::value)
                .toList();
    }
}
