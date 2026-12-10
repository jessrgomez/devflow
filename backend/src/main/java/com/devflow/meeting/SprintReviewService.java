package com.devflow.meeting;

import com.devflow.activity.ActivityService;
import com.devflow.auth.ProjectPermission;
import com.devflow.bug.BugMeta;
import com.devflow.common.ConflictException;
import com.devflow.common.FieldErrors;
import com.devflow.common.Ids;
import com.devflow.common.NotFoundException;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.live.LiveUpdates;
import com.devflow.meeting.MeetingWorkflows.Context;
import com.devflow.meeting.SprintReviewResponses.ApprovalRequest;
import com.devflow.meeting.SprintReviewResponses.Assessment;
import com.devflow.meeting.SprintReviewResponses.AssessmentRequest;
import com.devflow.meeting.SprintReviewResponses.Blockers;
import com.devflow.meeting.SprintReviewResponses.BugRef;
import com.devflow.meeting.SprintReviewResponses.CompletedTask;
import com.devflow.meeting.SprintReviewResponses.PendingTask;
import com.devflow.meeting.SprintReviewResponses.Progress;
import com.devflow.meeting.SprintReviewResponses.Qa;
import com.devflow.meeting.SprintReviewResponses.QaFailure;
import com.devflow.meeting.SprintReviewResponses.SprintInfo;
import com.devflow.meeting.SprintReviewResponses.SprintReview;
import com.devflow.notification.NotificationService;
import com.devflow.notification.NotificationSubject;
import com.devflow.project.Project;
import com.devflow.sprint.Sprint;
import com.devflow.sprint.SprintRepository;
import com.devflow.task.TaskMeta;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sprint Review: the meeting's sprint (an existing sprint of its project; DevFlow has no sprint
 * planning yet, so sprints come from the data) reviewed from its real records, and release readiness
 * assessments recorded by people.
 *
 *   GET  /api/meetings/{id}/sprint-review                                    meetings.view
 *   POST /api/meetings/{id}/sprint-review/assessments                        meetings.manage: record one
 *   POST /api/meetings/{id}/sprint-review/assessments/{assessmentId}/approve  releases.manage: approve the newest
 *
 * The sprint's work is exactly the tasks whose sprint it is (tasks.sprint_id), nothing else of the
 * project. Progress counts their own statuses; QA counts the QA Center's test cases linked to those
 * tasks by their newest result (pass rate: passed of executed, never counting tests not run); defects
 * are bugs reported from those tests or about those tasks. Bugs are left out for people without Issues
 * & Bugs, QA for people without the QA Center. Nothing here changes a task, a bug, a release or a
 * deployment; an assessment is a record of what people concluded, never worked out from the counts.
 * Assessments are in the activity feed and go out live ("meeting.workflow"); the organizer is told.
 */
@Service
public class SprintReviewService {

    static final int NOTES_MAX = 1000;
    static final int TEXT_MAX = 2000;
    private static final Set<String> IN_PROGRESS = Set.of("in_progress", "in_review", "qa");
    private static final Set<String> RESOLVED_BUGS = Set.of(BugMeta.VERIFIED, BugMeta.CLOSED);

    private final MeetingWorkflows workflows;
    private final MeetingRepository meetings;
    private final SprintRepository sprints;
    private final ActivityService activity;
    private final NotificationService notifications;
    private final LiveUpdates live;
    private final TimeSource time;
    private final JdbcTemplate jdbc;

    public SprintReviewService(MeetingWorkflows workflows, MeetingRepository meetings, SprintRepository sprints,
            ActivityService activity, NotificationService notifications, LiveUpdates live, TimeSource time,
            JdbcTemplate jdbc) {
        this.workflows = workflows;
        this.meetings = meetings;
        this.sprints = sprints;
        this.activity = activity;
        this.notifications = notifications;
        this.live = live;
        this.time = time;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public SprintReview get(String meetingId) {
        return review(workflows.read(meetingId, MeetingTypes.SPRINT_REVIEW));
    }

    /** Records a release readiness assessment of the sprint (meetings.manage). */
    @Transactional
    public SprintReview assess(String meetingId, AssessmentRequest request) {
        Context context = workflows.change(meetingId, MeetingTypes.SPRINT_REVIEW);
        workflows.require(context.project(), ProjectPermission.MANAGE_MEETINGS,
                "Recording a release readiness assessment takes “Schedule meetings”, which your roles here don’t give.");
        Sprint sprint = requireSprint(context);
        AssessmentRequest body = request == null
                ? new AssessmentRequest(null, null, null, null, null, null, null, null) : request;

        String result = Text.trim(body.result());
        String justification = Text.trim(body.justification());
        String concerns = Text.trim(body.concerns());
        Map<String, String> notes = new LinkedHashMap<>();
        notes.put("developmentNotes", Text.trim(body.developmentNotes()));
        notes.put("qaNotes", Text.trim(body.qaNotes()));
        notes.put("bugNotes", Text.trim(body.bugNotes()));
        notes.put("blockerNotes", Text.trim(body.blockerNotes()));
        notes.put("deploymentNotes", Text.trim(body.deploymentNotes()));
        FieldErrors errors = new FieldErrors();
        if (!SprintReviewResponses.RESULTS.containsKey(result)) {
            errors.add("result", "Choose the assessment’s result.");
        }
        if (justification.isEmpty()) {
            errors.add("justification", "Say why: what the team based this on.");
        } else if (justification.length() > TEXT_MAX) {
            errors.add("justification", "Keep it under " + TEXT_MAX + " characters.");
        }
        if ("ready_with_known_issues".equals(result) && concerns.isEmpty()) {
            errors.add("concerns", "List the known issues.");
        } else if (concerns.length() > TEXT_MAX) {
            errors.add("concerns", "Keep it under " + TEXT_MAX + " characters.");
        }
        notes.forEach((field, text) -> {
            if (text.length() > NOTES_MAX) {
                errors.add(field, "Keep it under " + NOTES_MAX + " characters.");
            }
        });
        errors.throwIfAny();

        jdbc.update("insert into sprint_review_assessments (id, meeting_id, sprint_id, result, development_notes,"
                + " qa_notes, bug_notes, blocker_notes, deployment_notes, justification, concerns, assessed_by,"
                + " assessed_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", Ids.newId("sra"),
                context.meeting().getId(), sprint.getId(), result, notes.get("developmentNotes"), notes.get("qaNotes"),
                notes.get("bugNotes"), notes.get("blockerNotes"), notes.get("deploymentNotes"), justification, concerns,
                workflows.me(), MeetingWorkflows.utc(time.now()));
        String label = SprintReviewResponses.RESULTS.get(result);
        activity.recordForMeeting(context.project().getId(), context.meeting().getId(), "assessed release readiness in",
                Text.truncate(context.meeting().getTitle(), 60), Text.truncate(sprint.getName() + ": " + label, 255));
        notifications.notify(context.meeting().getCreatedBy(), "meeting_action", context.project().getId(),
                "assessed release readiness in", Text.truncate(context.meeting().getTitle(), 60),
                Text.truncate(sprint.getName() + ": " + label, 255),
                NotificationSubject.meeting(context.meeting().getId()));
        live.meetingWorkflowChanged(context.project().getId(), context.meeting().getId(), "sprint_review");
        return review(context);
    }

    /** Approves the newest assessment (releases.manage). It still changes no release or deployment. */
    @Transactional
    public SprintReview approve(String meetingId, String assessmentId, ApprovalRequest request) {
        Context context = workflows.change(meetingId, MeetingTypes.SPRINT_REVIEW);
        workflows.require(context.project(), ProjectPermission.MANAGE_RELEASES,
                "Approving a release readiness assessment takes “Plan releases”, which your roles here don’t give.");
        // Locking reads (the latest committed rows): the meeting's assessments of its current sprint.
        Sprint sprint = requireSprint(context);
        List<Map<String, Object>> rows = jdbc.queryForList("select id, approved_at from sprint_review_assessments"
                + " where meeting_id = ? and sprint_id = ? order by assessed_at desc, id desc for update",
                context.meeting().getId(), sprint.getId());
        if (rows.stream().noneMatch(row -> row.get("id").equals(assessmentId))) {
            throw new NotFoundException("This assessment isn’t part of this sprint review.");
        }
        if (!rows.get(0).get("id").equals(assessmentId)) {
            throw new ConflictException("A newer assessment was recorded since. Approve that one instead.");
        }
        if (rows.get(0).get("approved_at") != null) {
            throw new ConflictException("This assessment is already approved.");
        }
        String notes = Text.trim(request == null ? null : request.notes());
        if (notes.length() > NOTES_MAX) {
            throw com.devflow.common.ValidationException.of("notes", "Keep it under " + NOTES_MAX + " characters.");
        }
        jdbc.update("update sprint_review_assessments set approved_by = ?, approved_at = ?, approval_notes = ?"
                + " where id = ?", workflows.me(), MeetingWorkflows.utc(time.now()), notes, assessmentId);
        activity.recordForMeeting(context.project().getId(), context.meeting().getId(), "approved the release readiness assessment in",
                Text.truncate(context.meeting().getTitle(), 60), null);
        live.meetingWorkflowChanged(context.project().getId(), context.meeting().getId(), "sprint_review");
        return review(context);
    }

    // ---------- The review ----------

    private Sprint requireSprint(Context context) {
        String sprintId = context.meeting().getSprintId();
        if (sprintId == null) {
            throw new NotFoundException("This sprint review has no sprint.");
        }
        return sprints.findById(sprintId)
                .filter(sprint -> sprint.getProjectId().equals(context.project().getId()))
                .orElseThrow(() -> new NotFoundException("This sprint review’s sprint no longer exists."));
    }

    /** A sprint task as read. */
    private record Row(String id, String key, String title, String type, String status, String bugStatus,
            String severity, String priority, String assigneeId, LocalDate dueDate, int reopenCount,
            Instant bugResolvedAt) {

        boolean isBug() {
            return TaskMeta.BUG.equals(type);
        }

        boolean isDone() {
            return TaskMeta.DONE.equals(status);
        }
    }

    private SprintReview review(Context context) {
        Project project = context.project();
        Sprint sprint = requireSprint(context);
        boolean seesBugs = workflows.has(project, ProjectPermission.VIEW_BUGS);
        boolean seesQa = workflows.has(project, ProjectPermission.VIEW_QA);
        LocalDate today = time.todayUtc();

        List<Row> rows = jdbc.query("""
                select t.id, t.task_key, t.title, t.type, t.status, t.priority, t.assignee_id, t.due_date,
                       b.status as bug_status, b.severity, b.reopen_count, b.closed_at, b.status_changed_at
                from tasks t left join bug_details b on b.task_id = t.id
                where t.sprint_id = ? and t.project_id = ?
                order by t.task_number""", (row, n) -> {
                    String bugStatus = row.getString("bug_status");
                    LocalDateTime resolved = BugMeta.CLOSED.equals(bugStatus)
                            ? row.getObject("closed_at", LocalDateTime.class)
                            : BugMeta.VERIFIED.equals(bugStatus) ? row.getObject("status_changed_at", LocalDateTime.class)
                            : null;
                    return new Row(row.getString("id"), row.getString("task_key"), row.getString("title"),
                            row.getString("type"), row.getString("status"), bugStatus, row.getString("severity"),
                            row.getString("priority"), row.getString("assignee_id"),
                            row.getObject("due_date") == null ? null : row.getObject("due_date", LocalDate.class),
                            row.getInt("reopen_count"), MeetingWorkflows.instant(resolved));
                }, sprint.getId(), project.getId());
        List<Row> allTasks = rows;
        List<Row> tasks = rows.stream().filter(row -> seesBugs || !row.isBug()).toList();
        List<String> taskIds = allTasks.stream().map(Row::id).toList();

        Map<String, Instant> completedAt = completedAt(project, tasks);
        BlockerFacts blockerFacts = blockerFacts(project, taskIds);
        Set<String> blockedIds = blockerFacts.blocked();
        Map<String, String> reasons = blockerFacts.reasons();

        List<CompletedTask> completed = new ArrayList<>();
        List<PendingTask> pending = new ArrayList<>();
        int done = 0;
        int inProgress = 0;
        int toDo = 0;
        int blocked = 0;
        for (Row row : tasks) {
            if (row.isDone()) {
                done++;
                completed.add(new CompletedTask(row.id(), row.key(), row.title(), row.type(), row.assigneeId(),
                        row.isBug() ? row.bugResolvedAt() : completedAt.get(row.key())));
                continue;
            }
            if (IN_PROGRESS.contains(row.status())) {
                inProgress++;
            } else {
                toDo++;
            }
            boolean isBlocked = blockedIds.contains(row.id());
            blocked += isBlocked ? 1 : 0;
            pending.add(new PendingTask(row.id(), row.key(), row.title(), row.type(), row.status(), row.bugStatus(),
                    row.assigneeId(), row.dueDate(), row.dueDate() != null && row.dueDate().isBefore(today), isBlocked,
                    reasons.get(row.id())));
        }
        Progress progress = new Progress(tasks.size(), done, inProgress, toDo, blocked);

        // ---------- QA and defects ----------
        Qa qa = null;
        List<QaFailure> failures = List.of();
        Set<String> defectIds = new LinkedHashSet<>();
        if (seesQa && !tasks.isEmpty()) {
            // Without Issues & Bugs, tests of bugs are left out too (as the bugs are, everywhere here).
            QaFacts facts = qaFacts(project, seesBugs ? allTasks : tasks, seesBugs);
            failures = facts.failures();
            defectIds.addAll(facts.defectIds());
            qa = facts.qa();
        } else if (seesQa) {
            qa = new Qa(0, 0, 0, 0, 0, 0, null, seesBugs ? 0 : null, seesBugs ? 0 : null);
        }
        List<BugRef> outstanding = List.of();
        if (seesBugs) {
            if (!taskIds.isEmpty()) {
                defectIds.addAll(jdbc.queryForList("select task_id from bug_details where related_task_id in ("
                        + placeholders(taskIds) + ")", String.class, taskIds.toArray()));
            }
            Map<String, BugRef> defects = bugRefs(project, defectIds);
            if (qa != null) {
                int reopened = (int) defects.values().stream().filter(bug -> bug.reopenCount() > 0).count();
                qa = new Qa(qa.testCases(), qa.executed(), qa.notExecuted(), qa.passed(), qa.failed(), qa.blocked(),
                        qa.passRate(), defects.size(), reopened);
            }
            Map<String, BugRef> open = new LinkedHashMap<>();
            for (Row row : tasks) {
                if (row.isBug() && !RESOLVED_BUGS.contains(row.bugStatus())) {
                    open.put(row.id(), new BugRef(row.id(), row.key(), row.title(), row.bugStatus(), row.severity(),
                            row.priority(), row.assigneeId(), row.reopenCount()));
                }
            }
            defects.values().stream().filter(bug -> !RESOLVED_BUGS.contains(bug.status()))
                    .forEach(bug -> open.putIfAbsent(bug.taskId(), bug));
            outstanding = open.values().stream()
                    .sorted((a, b) -> Integer.compare(BugMeta.SEVERITIES.indexOf(a.severity()),
                            BugMeta.SEVERITIES.indexOf(b.severity())))
                    .toList();
        }

        boolean ended = sprint.getEndDate().isBefore(today);
        List<PendingTask> blockedTasks = pending.stream().filter(PendingTask::blocked).toList();
        List<PendingTask> delayed = pending.stream().filter(task -> ended || task.overdue()).toList();
        boolean open = !context.meeting().isCancelled();
        return new SprintReview(context.meeting().getId(),
                new SprintInfo(sprint.getId(), sprint.getName(), sprint.getGoal(), sprint.getStartDate(),
                        sprint.getEndDate(), ended),
                !seesBugs, !seesQa, progress, completed, pending, qa,
                new Blockers(blockedTasks, outstanding, delayed, failures), assessments(context, sprint, seesBugs, seesQa),
                open && workflows.has(project, ProjectPermission.MANAGE_MEETINGS),
                open && workflows.has(project, ProjectPermission.MANAGE_RELEASES));
    }

    private record QaFacts(Qa qa, List<QaFailure> failures, Set<String> defectIds) {
    }

    /** The test cases linked to the sprint's tasks and their results: two queries. */
    private QaFacts qaFacts(Project project, List<Row> tasks, boolean seesBugs) {
        Map<String, Row> byId = tasks.stream().collect(Collectors.toMap(Row::id, row -> row));
        List<String> taskIds = List.copyOf(byId.keySet());
        record Case(String id, String key, String title, String taskId) {
        }
        List<Case> cases = jdbc.query("select id, case_key, title, task_id from test_cases where project_id = ?"
                + " and task_id in (" + placeholders(taskIds) + ") order by case_number", (row, n) -> new Case(
                        row.getString("id"), row.getString("case_key"), row.getString("title"), row.getString("task_id")),
                concat(project.getId(), taskIds));
        Map<String, String> latestStatus = new HashMap<>();
        Map<String, Instant> latestAt = new HashMap<>();
        Set<String> defects = new LinkedHashSet<>();
        if (!cases.isEmpty()) {
            List<String> caseIds = cases.stream().map(Case::id).toList();
            jdbc.query("select test_case_id, status, bug_task_id, executed_at from test_results where test_case_id in ("
                    + placeholders(caseIds) + ") order by executed_at, id", row -> {
                        // Oldest first: the last one seen for a case is its newest result.
                        latestStatus.put(row.getString("test_case_id"), row.getString("status"));
                        latestAt.put(row.getString("test_case_id"),
                                MeetingWorkflows.instant(row.getObject("executed_at", LocalDateTime.class)));
                        if (row.getString("bug_task_id") != null) {
                            defects.add(row.getString("bug_task_id"));
                        }
                    }, caseIds.toArray());
        }
        int passed = 0;
        int failed = 0;
        int blocked = 0;
        List<QaFailure> failures = new ArrayList<>();
        for (Case testCase : cases) {
            String status = latestStatus.get(testCase.id());
            if (status == null) {
                continue;
            }
            switch (status) {
                case "passed" -> passed++;
                case "failed" -> failed++;
                case "blocked" -> blocked++;
                default -> {
                }
            }
            if ("failed".equals(status) || "blocked".equals(status)) {
                Row task = byId.get(testCase.taskId());
                boolean hidden = task != null && task.isBug() && !seesBugs;
                failures.add(new QaFailure(testCase.id(), testCase.key(), testCase.title(), status,
                        hidden || task == null ? null : task.key(), latestAt.get(testCase.id())));
            }
        }
        int executed = latestStatus.size();
        Integer passRate = executed == 0 ? null : Math.round(passed * 100f / executed);
        Qa qa = new Qa(cases.size(), executed, cases.size() - executed, passed, failed, blocked, passRate,
                seesBugs ? 0 : null, seesBugs ? 0 : null);
        return new QaFacts(qa, failures, defects);
    }

    /** The bugs among these ids, of this project (one query). */
    private Map<String, BugRef> bugRefs(Project project, Collection<String> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<String> list = List.copyOf(ids);
        Map<String, BugRef> result = new LinkedHashMap<>();
        jdbc.query("select t.id, t.task_key, t.title, t.priority, t.assignee_id, b.status, b.severity, b.reopen_count"
                + " from tasks t join bug_details b on b.task_id = t.id where t.project_id = ? and t.type = 'bug'"
                + " and t.id in (" + placeholders(list) + ") order by t.task_number", row -> {
                    result.put(row.getString("id"), new BugRef(row.getString("id"), row.getString("task_key"),
                            row.getString("title"), row.getString("status"), row.getString("severity"),
                            row.getString("priority"), row.getString("assignee_id"), row.getInt("reopen_count")));
                }, concat(project.getId(), list));
        return result;
    }

    /** When each task was last moved to Done, from the activity feed (one query). */
    private Map<String, Instant> completedAt(Project project, List<Row> tasks) {
        List<String> keys = tasks.stream().filter(row -> row.isDone() && !row.isBug()).map(Row::key).toList();
        if (keys.isEmpty()) {
            return Map.of();
        }
        Map<String, Instant> result = new HashMap<>();
        jdbc.query("select target, max(created_at) as at from activity where project_id = ? and type = 'completed'"
                + " and target in (" + placeholders(keys) + ") group by target", row -> {
                    result.put(row.getString("target"),
                            MeetingWorkflows.instant(row.getObject("at", LocalDateTime.class)));
                }, concat(project.getId(), keys));
        return result;
    }

    /**
     * The sprint's tasks with a blocker not yet resolved in any of the project's standups (blocked), and
     * the latest such blocker's description per task (reasons) only from standups whose blockers the
     * viewer sees there (a participant, its organizer, or meetings.manage), as the standup shows them.
     * One query, and one for those standups.
     */
    private record BlockerFacts(Set<String> blocked, Map<String, String> reasons) {
    }

    private BlockerFacts blockerFacts(Project project, List<String> taskIds) {
        if (taskIds.isEmpty()) {
            return new BlockerFacts(Set.of(), Map.of());
        }
        record Reason(String taskId, String meetingId, String description) {
        }
        // Only standups that still are (not cancelled, still a Daily Standup): a blocker there can be resolved.
        List<Reason> reasons = jdbc.query("select bl.task_id, bl.meeting_id, bl.description from standup_blockers bl"
                + " join meetings m on m.id = bl.meeting_id where m.project_id = ? and m.cancelled_at is null"
                + " and m.meeting_type = 'standup' and bl.resolved_at is null"
                + " and bl.task_id in (" + placeholders(taskIds) + ") order by bl.created_at desc, bl.id desc",
                (row, n) -> new Reason(row.getString("task_id"), row.getString("meeting_id"),
                        row.getString("description")), concat(project.getId(), taskIds));
        if (reasons.isEmpty()) {
            return new BlockerFacts(Set.of(), Map.of());
        }
        Set<String> blocked = reasons.stream().map(Reason::taskId).collect(Collectors.toSet());
        boolean manages = workflows.has(project, ProjectPermission.MANAGE_MEETINGS);
        Set<String> visible = new HashSet<>();
        Set<String> standupIds = reasons.stream().map(Reason::meetingId).collect(Collectors.toSet());
        for (Meeting standup : meetings.findAllById(standupIds)) {
            if (manages || workflows.isOrganizer(standup)
                    || standup.invites(workflows.me(), project.getMemberIds())) {
                visible.add(standup.getId());
            }
        }
        Map<String, String> result = new HashMap<>();
        for (Reason reason : reasons) {
            if (visible.contains(reason.meetingId())) {
                result.putIfAbsent(reason.taskId(), reason.description());
            }
        }
        return new BlockerFacts(blocked, result);
    }

    /**
     * The meeting's assessments of its current sprint, newest first (one of an earlier sprint, if the
     * meeting's sprint was changed, stays stored but isn't shown or approvable). The QA and bug notes are
     * left out for people who don't see the QA Center or Issues & Bugs, as the facts they're about are.
     */
    private List<Assessment> assessments(Context context, Sprint sprint, boolean seesBugs, boolean seesQa) {
        List<Assessment> list = jdbc.query("select * from sprint_review_assessments where meeting_id = ?"
                + " and sprint_id = ? order by assessed_at desc, id desc", (row, n) -> new Assessment(row.getString("id"),
                        row.getString("sprint_id"), row.getString("result"), row.getString("development_notes"),
                        seesQa ? row.getString("qa_notes") : null, seesBugs ? row.getString("bug_notes") : null,
                        row.getString("blocker_notes"),
                        row.getString("deployment_notes"), row.getString("justification"), row.getString("concerns"),
                        row.getString("assessed_by"),
                        MeetingWorkflows.instant(row.getObject("assessed_at", LocalDateTime.class)),
                        row.getString("approved_by"),
                        MeetingWorkflows.instant(row.getObject("approved_at", LocalDateTime.class)),
                        row.getString("approval_notes"), n == 0), context.meeting().getId(), sprint.getId());
        return list;
    }

    /** "?, ?, ?" for an IN list (the values go in as parameters). */
    private static String placeholders(Collection<?> values) {
        return String.join(", ", java.util.Collections.nCopies(values.size(), "?"));
    }

    private static Object[] concat(String first, List<String> rest) {
        List<Object> all = new ArrayList<>();
        all.add(first);
        all.addAll(rest);
        return all.toArray();
    }
}
