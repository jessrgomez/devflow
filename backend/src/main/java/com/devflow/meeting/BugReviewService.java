package com.devflow.meeting;

import com.devflow.activity.ActivityService;
import com.devflow.auth.ProjectPermission;
import com.devflow.bug.BugMeta;
import com.devflow.bug.BugService;
import com.devflow.bug.TransitionRequest;
import com.devflow.common.ConflictException;
import com.devflow.common.FieldErrors;
import com.devflow.common.ForbiddenException;
import com.devflow.common.Ids;
import com.devflow.common.NotFoundException;
import com.devflow.common.PatchBody;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.common.ValidationException;
import com.devflow.live.LiveUpdates;
import com.devflow.meeting.BugReviewResponses.BugReview;
import com.devflow.meeting.BugReviewResponses.Decision;
import com.devflow.meeting.BugReviewResponses.DecisionRequest;
import com.devflow.meeting.BugReviewResponses.ReviewedBug;
import com.devflow.meeting.BugReviewResponses.Summary;
import com.devflow.meeting.MeetingWorkflows.Context;
import com.devflow.notification.NotificationService;
import com.devflow.notification.NotificationSubject;
import com.devflow.task.TaskMeta;
import jakarta.persistence.EntityManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bug Review: the bugs under review are the bugs linked to the meeting (meeting_work_items, linked
 * by whoever may schedule meetings, from the open bugs of the project). For each, the review records
 * a decision (confirmed, duplicate, cannot reproduce, ...), the discussion, follow-up notes and what
 * it proposes for the bug (severity, priority, developer, target date).
 *
 *   GET  /api/meetings/{id}/bug-review                          meetings.view + bugs.view
 *   PUT  /api/meetings/{id}/bug-review/{taskId}/decision        meetings.participate + invited (or the organizer)
 *   POST /api/meetings/{id}/bug-review/{taskId}/decision/approve  bugs.triage
 *   POST /api/meetings/{id}/bug-review/{taskId}/decision/apply    an approved decision; the bug's own permissions
 *
 * A decision never changes the bug by itself: someone who may triage bugs approves it, and only
 * "Apply to bug" makes the proposed changes, through BugService with the applier's own permissions
 * (editing, assigning, triaging: refused like any other change they couldn't make). Nothing is ever
 * closed or resolved from here. Rejecting a bug takes bugs.triage; an approved decision is final for
 * this review. Every step is in the activity feed with the bug's key (so it's left out for people
 * without Issues & Bugs) and goes out live ("meeting.workflow"); the developer is notified when a
 * decision is approved.
 */
@Service
public class BugReviewService {

    static final int DISCUSSION_MAX = 2000;
    static final int FOLLOW_UP_MAX = 1000;
    static final String NOT_INVITED = "Only the people invited to this bug review (and its organizer) record decisions"
            + " in it.";
    /** Decisions that mean the bug is real and can be worked on: applying them triages an open bug. */
    private static final List<String> TRIAGES = List.of("confirmed", "ready_for_development");

    private static final String BUGS_SQL = """
            select t.id, t.task_key, t.title, t.description, t.priority, t.assignee_id, t.reporter_id, t.created_at,
                   b.status as bug_status, b.severity, b.steps_to_reproduce, b.expected_result, b.actual_result,
                   b.environment, b.browser_device, b.reopen_count,
                   (l.task_id is not null) as in_review,
                   d.id as d_id, d.decision, d.discussion, d.follow_up, d.proposed_severity, d.proposed_priority,
                   d.proposed_assignee_id, d.target_date, d.status as d_status, d.proposed_by, d.proposed_at,
                   d.updated_at as d_updated_at, d.approved_by, d.approved_at, d.applied_by, d.applied_at,
                   d.version as d_version
            from tasks t
            join bug_details b on b.task_id = t.id
            left join meeting_work_items l on l.meeting_id = ? and l.task_id = t.id
            left join bug_review_decisions d on d.meeting_id = ? and d.task_id = t.id
            where t.id in (select task_id from meeting_work_items where meeting_id = ?
                           union select task_id from bug_review_decisions where meeting_id = ?)
              and t.type = 'bug' and t.project_id = ?
            order by field(b.severity, 'critical', 'major', 'minor', 'trivial'), l.linked_at, t.task_number""";

    private final MeetingWorkflows workflows;
    private final BugService bugs;
    private final ActivityService activity;
    private final NotificationService notifications;
    private final LiveUpdates live;
    private final TimeSource time;
    private final JdbcTemplate jdbc;
    private final EntityManager entityManager;

    public BugReviewService(MeetingWorkflows workflows, BugService bugs, ActivityService activity,
            NotificationService notifications, LiveUpdates live, TimeSource time, JdbcTemplate jdbc,
            EntityManager entityManager) {
        this.entityManager = entityManager;
        this.workflows = workflows;
        this.bugs = bugs;
        this.activity = activity;
        this.notifications = notifications;
        this.live = live;
        this.time = time;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public BugReview get(String meetingId) {
        Context context = workflows.read(meetingId, MeetingTypes.BUG_REVIEW);
        workflows.requireModule(context.project(), ProjectPermission.VIEW_BUGS);
        return review(context);
    }

    /** Records (or changes) the review's decision on a bug. If-Match: the decision's version (optional). */
    @Transactional
    public BugReview decide(String meetingId, String taskId, DecisionRequest request, Long expectedVersion) {
        Context context = workflows.change(meetingId, MeetingTypes.BUG_REVIEW);
        workflows.requireModule(context.project(), ProjectPermission.VIEW_BUGS);
        workflows.require(context.project(), ProjectPermission.PARTICIPATE_MEETINGS, MeetingWorkflows.PARTICIPATE_MESSAGE);
        if (!workflows.isParticipant(context) && !workflows.isOrganizer(context.meeting())) {
            throw new ForbiddenException(NOT_INVITED);
        }
        ReviewedBug bug = requireBug(context, taskId, true);
        DecisionRequest body = request == null ? new DecisionRequest(null, null, null, null, null, null, null) : request;

        String decision = Text.trim(body.decision());
        String discussion = Text.trim(body.discussion());
        String followUp = Text.trim(body.followUp());
        String severity = Text.trimToNull(body.proposedSeverity());
        String priority = Text.trimToNull(body.proposedPriority());
        String assignee = Text.trimToNull(body.proposedAssigneeId());
        FieldErrors errors = new FieldErrors();
        if (!BugReviewResponses.DECISIONS.containsKey(decision)) {
            errors.add("decision", "Choose the review’s decision.");
        }
        if (discussion.length() > DISCUSSION_MAX) {
            errors.add("discussion", "Keep it under " + DISCUSSION_MAX + " characters.");
        }
        if (followUp.length() > FOLLOW_UP_MAX) {
            errors.add("followUp", "Keep it under " + FOLLOW_UP_MAX + " characters.");
        }
        if (severity != null && !BugMeta.SEVERITIES.contains(severity)) {
            errors.add("proposedSeverity", "Choose a severity.");
        }
        if (priority != null && !TaskMeta.PRIORITIES.contains(priority)) {
            errors.add("proposedPriority", "Choose a priority.");
        }
        LocalDate targetDate = MeetingWorkflows.parseDate(body.targetDate(), "targetDate", "Use a date like 2026-12-07.");
        errors.throwIfAny();
        workflows.optionalMember(assignee, context.project(), "proposedAssigneeId");
        if ("rejected".equals(decision)) {
            workflows.require(context.project(), ProjectPermission.TRIAGE_BUGS,
                    "Only someone who may triage bugs can reject one.");
        }

        Map<String, Object> existing = lockedDecision(context, bug);
        if (existing != null && "approved".equals(existing.get("status"))) {
            throw new ConflictException("The decision on " + bug.key() + " was approved, so it can’t be changed in"
                    + " this review.");
        }
        if (existing != null && expectedVersion != null
                && expectedVersion != ((Number) existing.get("version")).longValue()) {
            throw ConflictException.outdated("Someone changed the decision on " + bug.key() + " after you opened it."
                    + " Check it again before you save.", review(context));
        }
        LocalDateTime now = MeetingWorkflows.utc(time.now());
        if (existing == null) {
            jdbc.update("insert into bug_review_decisions (id, meeting_id, task_id, decision, discussion, follow_up,"
                    + " proposed_severity, proposed_priority, proposed_assignee_id, target_date, status, proposed_by,"
                    + " proposed_at, updated_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'proposed', ?, ?, ?)",
                    Ids.newId("brd"), context.meeting().getId(), bug.taskId(), decision, discussion, followUp, severity,
                    priority, assignee, targetDate, workflows.me(), now, now);
        } else {
            // Whoever changes a proposal proposes it from now on.
            jdbc.update("update bug_review_decisions set decision = ?, discussion = ?, follow_up = ?,"
                    + " proposed_severity = ?, proposed_priority = ?, proposed_assignee_id = ?, target_date = ?,"
                    + " proposed_by = ?, updated_at = ?, version = version + 1 where id = ?", decision, discussion,
                    followUp, severity, priority, assignee, targetDate, workflows.me(), now, existing.get("id"));
        }
        activity.recordForMeeting(context.project().getId(), context.meeting().getId(), "recorded a review decision on", bug.key(),
                Text.truncate(BugReviewResponses.DECISIONS.get(decision) + " · " + context.meeting().getTitle(), 255));
        live.meetingWorkflowChanged(context.project().getId(), context.meeting().getId(), "bug_review");
        return review(context);
    }

    /**
     * Approves the decision (bugs.triage). It isn't applied to the bug yet: see {@link #apply}.
     * {@code expectedVersion} (If-Match, optional): the decision's version the approver saw, so nobody
     * approves a proposal that changed after they read it.
     */
    @Transactional
    public BugReview approve(String meetingId, String taskId, Long expectedVersion) {
        Context context = workflows.change(meetingId, MeetingTypes.BUG_REVIEW);
        workflows.requireModule(context.project(), ProjectPermission.VIEW_BUGS);
        workflows.require(context.project(), ProjectPermission.TRIAGE_BUGS,
                "Approving review decisions takes “Triage bugs”, which your roles here don’t give.");
        ReviewedBug bug = requireBug(context, taskId, false);
        Map<String, Object> locked = lockedDecision(context, bug);
        Decision decision = bug.decision();
        if (locked == null || decision == null) {
            throw new ConflictException("There’s no decision on " + bug.key() + " to approve yet.");
        }
        if ("approved".equals(locked.get("status"))) {
            throw new ConflictException("The decision on " + bug.key() + " is already approved.");
        }
        long version = ((Number) locked.get("version")).longValue();
        if ((expectedVersion != null && expectedVersion != version) || version != decision.version()) {
            throw ConflictException.outdated("The decision on " + bug.key() + " was changed after you opened it. Check"
                    + " it again before you approve it.", review(context));
        }
        LocalDateTime now = MeetingWorkflows.utc(time.now());
        jdbc.update("update bug_review_decisions set status = 'approved', approved_by = ?, approved_at = ?,"
                + " updated_at = ?, version = version + 1 where id = ?", workflows.me(), now, now, decision.id());
        String label = BugReviewResponses.DECISIONS.get(decision.decision());
        activity.recordForMeeting(context.project().getId(), context.meeting().getId(), "approved the review decision on", bug.key(),
                Text.truncate(label + " · " + context.meeting().getTitle(), 255));
        // The developer: the one the review proposes, else the bug's assignee (the key as the target, so
        // someone who can't see the bug isn't told).
        String developer = decision.proposedAssigneeId() != null ? decision.proposedAssigneeId() : bug.assigneeId();
        notifications.notify(developer, "meeting_action", context.project().getId(),
                "approved a review decision on", bug.key(), Text.truncate(label + ": " + context.meeting().getTitle(),
                        255), NotificationSubject.meeting(context.meeting().getId()));
        live.meetingWorkflowChanged(context.project().getId(), context.meeting().getId(), "bug_review");
        return review(context);
    }

    /**
     * Makes an approved decision's proposed changes to the bug, through the bug's own rules and the
     * applier's own permissions (refused, and nothing recorded, if they couldn't make them themselves):
     * severity and priority (editing bugs), the developer (assigning bugs) and, for a confirmed bug
     * that's still open, triaging it. The target date stays on the decision (bugs have no such field).
     */
    @Transactional
    public BugReview apply(String meetingId, String taskId) {
        Context context = workflows.change(meetingId, MeetingTypes.BUG_REVIEW);
        workflows.requireModule(context.project(), ProjectPermission.VIEW_BUGS);
        // Applying edits or triages the bug: one of those first (BugService then checks each change itself,
        // as for any edit or step: editing for severity and priority, assigning, triaging).
        if (!workflows.has(context.project(), ProjectPermission.UPDATE_BUGS)) {
            workflows.require(context.project(), ProjectPermission.TRIAGE_BUGS, "You can’t edit bugs in this project.");
        }
        ReviewedBug bug = requireBug(context, taskId, false);
        Map<String, Object> locked = lockedDecision(context, bug);
        Decision decision = bug.decision();
        if (locked == null || decision == null || !"approved".equals(locked.get("status"))) {
            throw new ConflictException("Only an approved decision can be applied to " + bug.key() + ".");
        }
        if (locked.get("applied_at") != null) {
            throw new ConflictException("This decision was already applied to " + bug.key() + ".");
        }
        Map<String, Object> changes = new HashMap<>();
        if (decision.proposedSeverity() != null && !decision.proposedSeverity().equals(bug.severity())) {
            changes.put("severity", decision.proposedSeverity());
        }
        if (decision.proposedPriority() != null && !decision.proposedPriority().equals(bug.priority())) {
            changes.put("priority", decision.proposedPriority());
        }
        if (decision.proposedAssigneeId() != null && !decision.proposedAssigneeId().equals(bug.assigneeId())) {
            changes.put("assigneeId", decision.proposedAssigneeId());
        }
        if (!changes.isEmpty()) {
            bugs.update(bug.key(), new PatchBody(changes), null);
        }
        if (TRIAGES.contains(decision.decision()) && BugMeta.OPEN.equals(bug.status())) {
            bugs.transition(bug.key(), new TransitionRequest("triage", BugMeta.OPEN, null), null);
        }
        LocalDateTime now = MeetingWorkflows.utc(time.now());
        jdbc.update("update bug_review_decisions set applied_by = ?, applied_at = ?, updated_at = ?,"
                + " version = version + 1 where id = ?", workflows.me(), now, now, decision.id());
        activity.recordForMeeting(context.project().getId(), context.meeting().getId(), "applied the review decision to", bug.key(),
                Text.truncate(BugReviewResponses.DECISIONS.get(decision.decision()) + " · "
                        + context.meeting().getTitle(), 255));
        live.meetingWorkflowChanged(context.project().getId(), context.meeting().getId(), "bug_review");
        // BugService's changes to the bug's details may still be waiting in Hibernate: write them first, so
        // the review read below (plain SQL) shows the bug as it now is.
        entityManager.flush();
        return review(context);
    }

    // ---------- Helpers ----------

    /**
     * The review's decision on the bug as it is now (a locking read, after the meeting's lock: it sees the
     * latest committed row, where the plain reads before may see an older snapshot); null when none.
     */
    private Map<String, Object> lockedDecision(Context context, ReviewedBug bug) {
        List<Map<String, Object>> rows = jdbc.queryForList("select id, status, version, applied_at from"
                + " bug_review_decisions where meeting_id = ? and task_id = ? for update", context.meeting().getId(),
                bug.taskId());
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * A bug of this review: under review (linked to the meeting) or, unless {@code mustBeInReview}, one
     * it already decided on. 404 otherwise.
     */
    private ReviewedBug requireBug(Context context, String taskId, boolean mustBeInReview) {
        return bugsOf(context).stream()
                .filter(bug -> bug.taskId().equals(taskId) && (bug.inReview() || !mustBeInReview))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("This bug isn’t in this review."));
    }

    private BugReview review(Context context) {
        List<ReviewedBug> list = bugsOf(context);
        int critical = 0;
        int highPriority = 0;
        int assigned = 0;
        int decided = 0;
        int approved = 0;
        int applied = 0;
        int deferred = 0;
        int duplicates = 0;
        int investigate = 0;
        for (ReviewedBug bug : list) {
            critical += "critical".equals(bug.severity()) ? 1 : 0;
            highPriority += "critical".equals(bug.priority()) || "high".equals(bug.priority()) ? 1 : 0;
            assigned += bug.assigneeId() != null ? 1 : 0;
            Decision decision = bug.decision();
            if (decision != null) {
                decided++;
                approved += "approved".equals(decision.status()) ? 1 : 0;
                applied += decision.appliedAt() != null ? 1 : 0;
                deferred += "deferred".equals(decision.decision()) ? 1 : 0;
                duplicates += "duplicate".equals(decision.decision()) ? 1 : 0;
                investigate += "needs_investigation".equals(decision.decision()) ? 1 : 0;
            }
        }
        // Pending: no decision yet, or one still waiting for approval.
        int pending = list.size() - approved;
        Summary summary = new Summary(list.size(), critical, highPriority, assigned, decided, pending, approved, applied,
                deferred, duplicates, investigate);
        boolean canPropose = !context.meeting().isCancelled()
                && workflows.has(context.project(), ProjectPermission.PARTICIPATE_MEETINGS)
                && (workflows.isParticipant(context) || workflows.isOrganizer(context.meeting()));
        boolean open = !context.meeting().isCancelled();
        boolean triages = workflows.has(context.project(), ProjectPermission.TRIAGE_BUGS);
        return new BugReview(context.meeting().getId(), canPropose, open && triages,
                open && (triages || workflows.has(context.project(), ProjectPermission.UPDATE_BUGS)),
                open && workflows.has(context.project(), ProjectPermission.MANAGE_MEETINGS), summary, list);
    }

    /**
     * One query for the bugs and their decisions, none per bug; only the meeting's own project (every
     * bug a meeting can link is from it, kept as a guard).
     */
    private List<ReviewedBug> bugsOf(Context context) {
        String meetingId = context.meeting().getId();
        return jdbc.query(BUGS_SQL, (row, n) -> bug(row), meetingId, meetingId, meetingId, meetingId,
                context.project().getId());
    }

    private static ReviewedBug bug(ResultSet row) throws SQLException {
        Decision decision = null;
        String severity = row.getString("severity");
        String priority = row.getString("priority");
        String assignee = row.getString("assignee_id");
        String status = row.getString("bug_status");
        if (row.getString("d_id") != null) {
            List<String> changes = new ArrayList<>();
            if (row.getString("proposed_severity") != null && !row.getString("proposed_severity").equals(severity)) {
                changes.add("severity");
            }
            if (row.getString("proposed_priority") != null && !row.getString("proposed_priority").equals(priority)) {
                changes.add("priority");
            }
            String proposedAssignee = row.getString("proposed_assignee_id");
            if (proposedAssignee != null && !proposedAssignee.equals(assignee)) {
                changes.add("assignee");
            }
            if (TRIAGES.contains(row.getString("decision")) && BugMeta.OPEN.equals(status)) {
                changes.add("triage");
            }
            decision = new Decision(row.getString("d_id"), row.getString("decision"), row.getString("discussion"),
                    row.getString("follow_up"), row.getString("proposed_severity"), row.getString("proposed_priority"),
                    proposedAssignee, row.getObject("target_date") == null ? null
                            : row.getObject("target_date", LocalDate.class),
                    row.getString("d_status"), row.getString("proposed_by"),
                    MeetingWorkflows.instant(row.getObject("proposed_at", LocalDateTime.class)),
                    MeetingWorkflows.instant(row.getObject("d_updated_at", LocalDateTime.class)),
                    row.getString("approved_by"),
                    MeetingWorkflows.instant(row.getObject("approved_at", LocalDateTime.class)),
                    row.getString("applied_by"),
                    MeetingWorkflows.instant(row.getObject("applied_at", LocalDateTime.class)),
                    row.getLong("d_version"), List.copyOf(changes));
        }
        return new ReviewedBug(row.getString("id"), row.getString("task_key"), row.getString("title"),
                row.getString("description"), status, severity, priority, row.getString("reporter_id"), assignee,
                MeetingWorkflows.instant(row.getObject("created_at", LocalDateTime.class)),
                row.getString("steps_to_reproduce"), row.getString("expected_result"), row.getString("actual_result"),
                row.getString("environment"), row.getString("browser_device"), row.getInt("reopen_count"),
                row.getBoolean("in_review"), decision);
    }
}
