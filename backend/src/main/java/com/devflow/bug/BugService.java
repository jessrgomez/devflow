package com.devflow.bug;

import com.devflow.activity.ActivityService;
import com.devflow.auth.AccessPolicy;
import com.devflow.auth.ProjectPermission;
import com.devflow.bug.BugResponses.AttachmentResponse;
import com.devflow.bug.BugResponses.BugEventResponse;
import com.devflow.bug.BugResponses.BugPage;
import com.devflow.bug.BugResponses.BugResponse;
import com.devflow.bug.BugResponses.BugSummary;
import com.devflow.bug.BugResponses.RelatedTask;
import com.devflow.bug.BugWorkflow.Action;
import com.devflow.bug.BugWorkflow.Denial;
import com.devflow.common.ConflictException;
import com.devflow.common.CurrentUser;
import com.devflow.common.FieldErrors;
import com.devflow.common.ForbiddenException;
import com.devflow.common.Ids;
import com.devflow.common.NotFoundException;
import com.devflow.common.PatchBody;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.common.ValidationException;
import com.devflow.live.LiveUpdates;
import com.devflow.notification.NotificationService;
import com.devflow.notification.NotificationSubject;
import com.devflow.project.Project;
import com.devflow.project.ProjectService;
import com.devflow.qa.EvidenceRules;
import com.devflow.task.Task;
import com.devflow.task.TaskMeta;
import com.devflow.task.TaskRequest;
import com.devflow.task.TaskService;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * Issues & Bugs: reporting, the list, editing, the workflow, attachments and each bug's
 * history. A bug is a task of type bug plus its {@link BugDetails}; changes to the task's
 * own fields go through TaskService, so the board, notifications and activity stay in step.
 *
 * Everything is checked here, whatever the client sends: who may work in the project
 * (AccessPolicy), who may take each workflow step (BugWorkflow), and the form rules
 * (BugValidator). The reporter is always the signed-in user and the key is generated.
 */
@Service
public class BugService {

    static final int ATTACHMENTS_MAX = 20;
    static final int SEARCH_TEXT_MAX = 100;
    static final int PAGE_SIZE_DEFAULT = 20;
    static final int PAGE_SIZE_MAX = 50;
    static final String ALL_PROJECTS = "all";

    /** An attachment's bytes with what the download needs to send them. */
    public record AttachmentDownload(String name, String contentType, byte[] content) {
    }

    private static final Map<String, String> FIELD_LABELS = Map.ofEntries(
            Map.entry("title", "title"),
            Map.entry("description", "description"),
            Map.entry("stepsToReproduce", "steps to reproduce"),
            Map.entry("expectedResult", "expected result"),
            Map.entry("actualResult", "actual result"),
            Map.entry("severity", "severity"),
            Map.entry("priority", "priority"),
            Map.entry("environment", "environment"),
            Map.entry("browserDevice", "browser/device"),
            Map.entry("assigneeId", "assignee"),
            Map.entry("relatedTaskId", "related task"));

    private final BugDetailsRepository details;
    private final BugEventRepository events;
    private final BugAttachmentRepository attachments;
    private final BugAttachmentFileRepository attachmentFiles;
    private final BugQuery query;
    private final TaskService tasks;
    private final ProjectService projects;
    private final ActivityService activity;
    private final NotificationService notifications;
    private final CurrentUser currentUser;
    private final TimeSource time;
    private final AccessPolicy access;
    private final LiveUpdates live;

    public BugService(BugDetailsRepository details, BugEventRepository events, BugAttachmentRepository attachments,
            BugAttachmentFileRepository attachmentFiles, BugQuery query, TaskService tasks, ProjectService projects,
            ActivityService activity, NotificationService notifications, CurrentUser currentUser, TimeSource time,
            AccessPolicy access, LiveUpdates live) {
        this.details = details;
        this.events = events;
        this.attachments = attachments;
        this.attachmentFiles = attachmentFiles;
        this.query = query;
        this.tasks = tasks;
        this.projects = projects;
        this.activity = activity;
        this.notifications = notifications;
        this.currentUser = currentUser;
        this.time = time;
        this.access = access;
        this.live = live;
    }

    // ---------- Every new bug, however it was created (here, the task form or the QA handoff) ----------

    @EventListener
    void onTaskCreated(TaskService.TaskCreated created) {
        Task task = created.task();
        if (!TaskMeta.BUG.equals(task.getType())) {
            return;
        }
        details.save(new BugDetails(task.getId(), BugMeta.SEVERITY_FOR_PRIORITY.get(task.getPriority()), time.now()));
        record(task, BugEvent.CREATED, null, BugMeta.OPEN, "reported the bug", "");
    }

    // ---------- Reading ----------

    /**
     * One page of bugs in a project, or in every project the signed-in user can see when
     * projectId is "all". Filters left out (or blank) aren't applied.
     */
    @Transactional(readOnly = true)
    public BugPage list(String projectId, String text, String status, String severity, String priority,
            String assigneeId, String sort, Integer page, Integer size) {
        FieldErrors errors = new FieldErrors();
        String scope = Text.trimToNull(projectId);
        List<String> projectIds = List.of();
        if (scope == null) {
            errors.add("projectId", "Choose a project, or all projects.");
        } else if (ALL_PROJECTS.equals(scope)) {
            projectIds = projects.visibleProjectIds(ProjectPermission.VIEW_BUGS); // every project whose bugs you can see
        } else {
            projectIds = List.of(projects.requireVisible(scope, ProjectPermission.VIEW_BUGS).getId());
        }
        String search = Text.trimToNull(text);
        if (search != null && search.length() > SEARCH_TEXT_MAX) {
            errors.add("q", "Search for up to " + SEARCH_TEXT_MAX + " characters.");
        }
        String statusFilter = checkChoice(errors, "status", status, BugMeta.STATUS_LABELS.keySet());
        String severityFilter = checkChoice(errors, "severity", severity, BugMeta.SEVERITIES);
        String priorityFilter = checkChoice(errors, "priority", priority, TaskMeta.PRIORITIES);
        String sortBy = Objects.requireNonNullElse(checkChoice(errors, "sort", sort, BugQuery.SORTS.keySet()),
                "newest");
        errors.throwIfAny();

        int pageSize = size == null ? PAGE_SIZE_DEFAULT : Math.clamp(size, 1, PAGE_SIZE_MAX);
        int pageNumber = page == null ? 0 : Math.max(page, 0);
        BugQuery.Result result = query.find(new BugQuery.Filters(projectIds, search, statusFilter, severityFilter,
                priorityFilter, Text.trimToNull(assigneeId), sortBy, pageNumber, pageSize));
        List<BugSummary> items = result.rows().stream()
                .map(row -> BugSummary.from(row.task(), row.details()))
                .toList();
        int totalPages = (int) ((result.total() + pageSize - 1) / pageSize);
        return new BugPage(items, pageNumber, pageSize, result.total(), totalPages, query.count(projectIds));
    }

    @Transactional(readOnly = true)
    public BugResponse get(String key) {
        Task task = requireTask(key);
        return response(task, detailsOf(task));
    }

    /** The bug's history, oldest first. */
    @Transactional(readOnly = true)
    public List<BugEventResponse> history(String key) {
        Task task = requireTask(key);
        return events.findByTaskIdOrderByCreatedAtAscIdAsc(task.getId()).stream()
                .map(BugEventResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public AttachmentDownload download(String attachmentId) {
        BugAttachment attachment = attachments.findById(attachmentId)
                .orElseThrow(() -> new NotFoundException("This file no longer exists."));
        projects.requireVisible(tasks.requireVisible(attachment.getTaskId()).getProjectId(), ProjectPermission.VIEW_BUGS);
        BugAttachmentFile file = attachmentFiles.findById(attachmentId)
                .orElseThrow(() -> new NotFoundException("This file no longer exists."));
        return new AttachmentDownload(attachment.getName(), attachment.getContentType(), file.getContent());
    }

    // ---------- Reporting and editing ----------

    @Transactional
    public BugResponse create(String projectId, BugRequest request) {
        Project project = projects.require(projectId);
        access.requireWorkIn(project);
        access.require(project, ProjectPermission.CREATE_BUGS, "Your roles in this project can’t report bugs.");
        BugValidator.Values values = BugValidator.Values.of(request);
        FieldErrors errors = BugValidator.validate(values, null, project.getMemberIds(), null);
        checkRelatedTask(errors, values.relatedTaskId(), project.getId(), null, null);
        errors.throwIfAny();

        Task task = tasks.createTask(project.getId(), new TaskRequest(values.title(), values.description(),
                TaskMeta.BUG, TaskMeta.TODO, values.priority(), values.assigneeId(), null, null));
        BugDetails bug = detailsForUpdate(task);
        bug.apply(values);
        live.bugSaved(BugSummary.from(task, bug));
        return response(task, bug);
    }

    /**
     * Changes any of the form's fields; fields left out of the body keep their value. With
     * {@code expectedVersion} (If-Match), refused with 409 when the bug has been saved since.
     */
    @Transactional
    public BugResponse update(String key, PatchBody changes, Long expectedVersion) {
        Task task = requireTask(key);
        Project project = projects.require(task.getProjectId());
        access.requireWorkIn(project);
        access.require(project, ProjectPermission.UPDATE_BUGS, "You can’t edit bugs in this project.");
        BugDetails bug = detailsForUpdate(task);
        tasks.lockLatest(task);
        requireVersion(task, bug, expectedVersion, task.getKey() + " was changed by someone else after you opened it, "
                + "so your changes weren’t saved. Check the latest version, then make your change again.");
        requireNotLocked(task, bug);

        BugValidator.Values current = valuesOf(task, bug);
        BugValidator.Values values = new BugValidator.Values(
                Text.trim(changes.string("title", current.title())),
                Text.trim(changes.string("description", current.description())),
                Text.trim(changes.string("stepsToReproduce", current.stepsToReproduce())),
                Text.trim(changes.string("expectedResult", current.expectedResult())),
                Text.trim(changes.string("actualResult", current.actualResult())),
                changes.string("severity", current.severity()),
                changes.string("priority", current.priority()),
                Text.trimToNull(changes.string("environment", current.environment())),
                Text.trim(changes.string("browserDevice", current.browserDevice())),
                Text.trimToNull(changes.string("assigneeId", current.assigneeId())),
                Text.trimToNull(changes.string("relatedTaskId", current.relatedTaskId())));
        FieldErrors errors = BugValidator.validate(values, bug, project.getMemberIds(), task.getAssigneeId());
        checkRelatedTask(errors, values.relatedTaskId(), project.getId(), task.getId(), bug.getRelatedTaskId());
        errors.throwIfAny();

        List<String> changed = changedFields(current, values);
        if (changed.isEmpty()) {
            return response(task, bug);
        }
        Map<String, Object> taskChanges = new HashMap<>();
        taskChanges.put("title", values.title());
        taskChanges.put("description", values.description());
        taskChanges.put("priority", values.priority());
        taskChanges.put("assigneeId", values.assigneeId());
        tasks.update(task.getId(), new PatchBody(taskChanges));
        bug.apply(values);
        record(task, BugEvent.UPDATED, null, null, "changed the " + String.join(", ", changed), "");
        live.bugSaved(BugSummary.from(task, bug));
        return response(task, bug);
    }

    @Transactional
    public BugResponse attach(String key, List<MultipartFile> files) {
        Task task = requireTask(key);
        Project project = projects.require(task.getProjectId());
        access.requireWorkIn(project);
        access.require(project, ProjectPermission.UPDATE_BUGS, "You can’t edit bugs in this project.");
        BugDetails bug = detailsForUpdate(task);
        tasks.lockLatest(task);
        requireNotLocked(task, bug);

        List<MultipartFile> uploads = files == null ? List.of()
                : files.stream().filter(file -> !file.isEmpty() || !fileName(file).isEmpty()).toList();
        FieldErrors errors = new FieldErrors();
        long existing = attachments.countByTaskId(task.getId());
        if (uploads.isEmpty()) {
            errors.add("files", "Choose a file to attach.");
        } else if (uploads.size() > EvidenceRules.MAX_ITEMS) {
            errors.add("files", "Attach up to " + EvidenceRules.MAX_ITEMS + " files at a time.");
        } else if (existing + uploads.size() > ATTACHMENTS_MAX) {
            errors.add("files", "A bug can have up to " + ATTACHMENTS_MAX + " attachments (this one has "
                    + existing + ").");
        }
        for (int i = 0; i < uploads.size(); i++) {
            String problem = EvidenceRules.checkFile(fileName(uploads.get(i)), uploads.get(i).getSize());
            if (problem != null) {
                errors.add("files." + i, problem);
            }
        }
        errors.throwIfAny();

        Instant now = time.now();
        for (int i = 0; i < uploads.size(); i++) {
            MultipartFile upload = uploads.get(i);
            String name = fileName(upload);
            // A millisecond apart, so the files keep the order they were chosen in.
            BugAttachment attachment = attachments.save(new BugAttachment(Ids.newId("ba"), task.getId(), name,
                    EvidenceRules.CONTENT_TYPES.get(EvidenceRules.extension(name)), upload.getSize(),
                    currentUser.id(), now.plusMillis(i)));
            attachmentFiles.save(new BugAttachmentFile(attachment.getId(), bytesOf(upload)));
        }
        record(task, BugEvent.ATTACHMENT, null, null, uploads.size() == 1 ? "attached " + fileName(uploads.get(0))
                : "attached " + uploads.size() + " files", "");
        tasks.touch(task); // a new version, so If-Match sees the files
        live.bugSaved(BugSummary.from(task, bug));
        return response(task, bug);
    }

    // ---------- The workflow ----------

    /**
     * Takes a workflow step. When the bug has moved since the client saw it (expectedStatus) or has been
     * saved since (expectedVersion, If-Match): 409 version_conflict with the bug as it is now. Someone
     * who may not take the step gets their 403 first, without the bug.
     */
    @Transactional
    public BugResponse transition(String key, TransitionRequest request, Long expectedVersion) {
        Task task = requireTask(key);
        access.requireWorkIn(projects.require(task.getProjectId()));
        Action action = Action.fromValue(request.action())
                .orElseThrow(() -> ValidationException.of("action", "Choose what to do with this bug."));
        BugDetails bug = detailsForUpdate(task);
        tasks.lockLatest(task);
        Denial denial = BugWorkflow.denial(action, actor(task), state(task, bug), time.now());
        if (denial != null && denial.kind() == Denial.Kind.NOT_ALLOWED) {
            throw new ForbiddenException(denial.message()); // permissions first, as for edits
        }
        requireVersion(task, bug, expectedVersion, task.getKey() + " was changed by someone else after you opened it, "
                + "so this step wasn’t taken. Check it again before you continue.");
        if (request.expectedStatus() != null && !request.expectedStatus().equals(bug.getStatus())) {
            throw ConflictException.outdated(task.getKey() + " has just been moved to "
                    + BugMeta.STATUS_LABELS.get(bug.getStatus()) + ". Check it again before you continue.",
                    response(task, bug));
        }
        if (denial != null) {
            throw switch (denial.kind()) {
                case STATE -> new ConflictException(denial.message());
                case MISSING_INFO -> ValidationException.of("assigneeId", denial.message());
                case NOT_ALLOWED -> new ForbiddenException(denial.message());
            };
        }
        String note = Text.trim(request.note());
        String noteProblem = BugWorkflow.noteProblem(action, note);
        if (noteProblem != null) {
            throw ValidationException.of("note", noteProblem);
        }
        move(task, bug, action, note);
        return response(task, bug);
    }

    // ---------- QA Center (TestResultService), in the caller's transaction ----------

    /** A bug handed over from a failed test starts with the test's steps, expectations and outcome. */
    public void describeFromTest(Task task, String steps, String expected, String actual) {
        detailsForUpdate(task).describe(Text.truncate(steps, BugValidator.STEPS_MAX),
                Text.truncate(expected, BugValidator.RESULT_MAX), Text.truncate(actual, BugValidator.RESULT_MAX));
    }

    /**
     * A test failed again on a bug that was fixed: it fails QA (ready for QA, QA testing) or
     * is reopened (verified, closed). A bug still being worked on is left as it is.
     * Problems are reported on {@code field} of the result form.
     */
    public void sendBackFromTest(Task task, String note, String field) {
        BugDetails bug = detailsForUpdate(task);
        Action action = switch (bug.getStatus()) {
            case BugMeta.READY_FOR_QA, BugMeta.QA_TESTING -> Action.FAIL_QA;
            case BugMeta.VERIFIED, BugMeta.CLOSED -> Action.REOPEN;
            default -> null;
        };
        if (action != null) {
            moveFromTest(task, bug, action, note, field);
        }
    }

    /** A retest passed: the fix is verified (taken into QA testing first if it wasn't yet). */
    public void verifyFromTest(Task task, String note, String field) {
        BugDetails bug = detailsForUpdate(task);
        switch (bug.getStatus()) {
            case BugMeta.READY_FOR_QA -> {
                moveFromTest(task, bug, Action.START_QA, "", field);
                moveFromTest(task, bug, Action.PASS_QA, note, field);
            }
            case BugMeta.QA_TESTING -> moveFromTest(task, bug, Action.PASS_QA, note, field);
            case BugMeta.VERIFIED, BugMeta.CLOSED -> {
                // already verified
            }
            default -> throw ValidationException.of(field, task.getKey() + " isn’t ready for QA yet (it’s "
                    + BugMeta.STATUS_LABELS.get(bug.getStatus()).toLowerCase(Locale.ROOT)
                    + "), so it can’t be verified.");
        }
    }

    private void moveFromTest(Task task, BugDetails bug, Action action, String note, String field) {
        Denial denial = BugWorkflow.denial(action, actor(task), state(task, bug), time.now());
        if (denial != null && denial.kind() == Denial.Kind.NOT_ALLOWED) {
            throw new ForbiddenException(denial.message());
        }
        if (denial != null) {
            throw ValidationException.of(field, denial.message());
        }
        move(task, bug, action, Text.truncate(note, BugWorkflow.NOTE_MAX));
    }

    /** Takes a step BugWorkflow has allowed: the bug, its board column, the history, activity and notifications. */
    private void move(Task task, BugDetails bug, Action action, String note) {
        String from = bug.getStatus();
        bug.moveTo(action.to(), currentUser.id(), time.now());
        tasks.moveBug(task, BugMeta.BOARD_STATUS.get(action.to()));
        record(task, BugEvent.TRANSITION, from, action.to(), action.summary(), note);
        activity.record(task.getProjectId(), "status_change", "moved", task.getKey(),
                "to " + BugMeta.STATUS_LABELS.get(action.to()));
        notifyAbout(task, action, note);
        live.bugSaved(BugSummary.from(task, bug));
    }

    /** Tells the people waiting on this step (never the person who took it). */
    private void notifyAbout(Task task, Action action, String note) {
        Set<String> recipients = new LinkedHashSet<>();
        String message = switch (action) {
            case TRIAGE -> {
                recipients.add(task.getAssigneeId());
                yield "triaged";
            }
            case START -> {
                recipients.add(task.getReporterId());
                yield "started work on";
            }
            case SUBMIT_FOR_QA -> {
                recipients.add(task.getReporterId());
                yield "marked a fix ready for QA:";
            }
            case START_QA -> {
                recipients.add(task.getAssigneeId());
                yield "started testing your fix for";
            }
            case PASS_QA -> {
                recipients.add(task.getAssigneeId());
                recipients.add(task.getReporterId());
                yield "verified the fix for";
            }
            case FAIL_QA -> {
                recipients.add(task.getAssigneeId());
                yield "failed QA on";
            }
            case CLOSE -> {
                recipients.add(task.getAssigneeId());
                yield "closed";
            }
            case REOPEN -> {
                recipients.add(task.getAssigneeId());
                yield "reopened";
            }
        };
        for (String recipientId : recipients) {
            notifications.notify(recipientId, "bug_status", task.getProjectId(), message, task.getKey(),
                    Text.truncate(note, 255), NotificationSubject.bug(task.getKey()));
        }
    }

    // ---------- Helpers ----------

    /** The bug with this key, if the signed-in user may see its project (404 / 403 otherwise). */
    private Task requireTask(String key) {
        String normalized = Text.trim(key).toUpperCase(Locale.ROOT);
        Task task = details.findBugTask(normalized)
                .orElseThrow(() -> new NotFoundException("Bug " + normalized + " was not found."));
        projects.requireVisible(task.getProjectId(), ProjectPermission.VIEW_BUGS);
        return task;
    }

    /** For reading. A bug added straight to the database without details reads as a new open bug. */
    private BugDetails detailsOf(Task task) {
        return details.findById(task.getId()).orElseGet(() -> defaultDetails(task));
    }

    /** Locked until the transaction ends, so the bug can't change under this request. */
    private BugDetails detailsForUpdate(Task task) {
        return details.findByIdForUpdate(task.getId()).orElseGet(() -> details.save(defaultDetails(task)));
    }

    private BugDetails defaultDetails(Task task) {
        return new BugDetails(task.getId(), BugMeta.SEVERITY_FOR_PRIORITY.get(task.getPriority()),
                task.getUpdatedAt());
    }

    /**
     * Under the bug's lock, on its task as last saved (TaskService.lockLatest): with {@code expectedVersion}
     * (If-Match: the version the client changed), refuses the change when it has been saved since,
     * with the bug as the caller sees it now.
     */
    private void requireVersion(Task task, BugDetails bug, Long expectedVersion, String message) {
        if (expectedVersion != null && !expectedVersion.equals(task.getVersion())) {
            throw ConflictException.outdated(message, response(task, bug));
        }
    }

    private static void requireNotLocked(Task task, BugDetails bug) {
        if (BugMeta.isLocked(bug.getStatus())) {
            throw new ConflictException(task.getKey() + " is closed. Reopen it to make changes.");
        }
    }

    /** The related task must be another task of the same project. A related task kept from before is fine. */
    private void checkRelatedTask(FieldErrors errors, String relatedTaskId, String projectId, String ownTaskId,
            String previousRelatedTaskId) {
        if (relatedTaskId == null || relatedTaskId.equals(previousRelatedTaskId)) {
            return;
        }
        boolean valid = !relatedTaskId.equals(ownTaskId) && tasks.find(relatedTaskId)
                .map(related -> related.getProjectId().equals(projectId))
                .orElse(false);
        if (!valid) {
            errors.add("relatedTaskId", "Choose another task in this project.");
        }
    }

    private static String checkChoice(FieldErrors errors, String field, String value,
            java.util.Collection<String> allowed) {
        String choice = Text.trimToNull(value);
        if (choice != null && !allowed.contains(choice)) {
            errors.add(field, "This " + field + " doesn’t exist.");
        }
        return choice;
    }

    private static BugValidator.Values valuesOf(Task task, BugDetails bug) {
        return new BugValidator.Values(task.getTitle(), task.getDescription(), bug.getStepsToReproduce(),
                bug.getExpectedResult(), bug.getActualResult(), bug.getSeverity(), task.getPriority(),
                bug.getEnvironment(), bug.getBrowserDevice(), task.getAssigneeId(), bug.getRelatedTaskId());
    }

    private static List<String> changedFields(BugValidator.Values before, BugValidator.Values after) {
        List<String> changed = new ArrayList<>();
        compare(changed, "title", before.title(), after.title());
        compare(changed, "description", before.description(), after.description());
        compare(changed, "stepsToReproduce", before.stepsToReproduce(), after.stepsToReproduce());
        compare(changed, "expectedResult", before.expectedResult(), after.expectedResult());
        compare(changed, "actualResult", before.actualResult(), after.actualResult());
        compare(changed, "severity", before.severity(), after.severity());
        compare(changed, "priority", before.priority(), after.priority());
        compare(changed, "environment", before.environment(), after.environment());
        compare(changed, "browserDevice", before.browserDevice(), after.browserDevice());
        compare(changed, "assigneeId", before.assigneeId(), after.assigneeId());
        compare(changed, "relatedTaskId", before.relatedTaskId(), after.relatedTaskId());
        return changed;
    }

    private static void compare(List<String> changed, String field, String before, String after) {
        if (!Objects.equals(before, after)) {
            changed.add(FIELD_LABELS.get(field));
        }
    }

    /** The signed-in user with their permissions in the bug's project. */
    private BugWorkflow.Actor actor(Task task) {
        return new BugWorkflow.Actor(currentUser.id(), access.accessIn(projects.require(task.getProjectId())));
    }

    private BugWorkflow.BugState state(Task task, BugDetails bug) {
        return new BugWorkflow.BugState(bug.getStatus(), task.getAssigneeId(), task.getReporterId(),
                bug.getClosedAt(), events.findFixerIds(task.getId()));
    }

    /** Adds a line to the bug's history, always after the previous one (the history is ordered by time). */
    private void record(Task task, String type, String fromStatus, String toStatus, String summary, String note) {
        Instant now = time.now();
        Instant last = events.findFirstByTaskIdOrderByCreatedAtDesc(task.getId())
                .map(BugEvent::getCreatedAt)
                .orElse(null);
        Instant at = last != null && !now.isAfter(last) ? last.plusMillis(1) : now;
        events.save(new BugEvent(Ids.newId("be"), task.getId(), currentUser.id(), type, fromStatus, toStatus,
                Text.truncate(summary, 255), note, at));
    }

    private BugResponse response(Task task, BugDetails bug) {
        Project project = projects.require(task.getProjectId());
        boolean canWork = access.canWorkIn(project);
        RelatedTask related = bug.getRelatedTaskId() == null ? null
                : tasks.find(bug.getRelatedTaskId()).map(RelatedTask::from).orElse(null);
        List<AttachmentResponse> files = attachments.findByTaskIdOrderByCreatedAtAscIdAsc(task.getId()).stream()
                .map(BugService::toResponse)
                .toList();
        List<String> actions = canWork ? BugWorkflow.available(actor(task), state(task, bug), time.now()) : List.of();
        return new BugResponse(task.getId(), task.getKey(), task.getProjectId(), task.getTitle(),
                task.getDescription(), bug.getStatus(), task.getStatus(), bug.getSeverity(), task.getPriority(),
                bug.getStepsToReproduce(), bug.getExpectedResult(), bug.getActualResult(), bug.getEnvironment(),
                bug.getBrowserDevice(), task.getAssigneeId(), task.getReporterId(), bug.getQaTesterId(), related,
                bug.getReopenCount(), bug.getStatusChangedAt(), bug.getClosedAt(), task.getCreatedAt(),
                task.getUpdatedAt(), files, actions,
                access.has(project, ProjectPermission.UPDATE_BUGS) && !BugMeta.isLocked(bug.getStatus()),
                task.getVersion());
    }

    /** A file's url is where it can be downloaded, on the address the client called. */
    private static AttachmentResponse toResponse(BugAttachment attachment) {
        String url = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/bug-attachments/{id}/content").buildAndExpand(attachment.getId()).toUriString();
        return new AttachmentResponse(attachment.getId(), attachment.getName(), url, attachment.getContentType(),
                attachment.getSize(), attachment.getUploadedById(), attachment.getCreatedAt());
    }

    /** The file's name without any folder some browsers include. */
    private static String fileName(MultipartFile file) {
        String name = Objects.requireNonNullElse(file.getOriginalFilename(), "");
        return name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
    }

    private static byte[] bytesOf(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException ex) {
            throw new UncheckedIOException("Could not read the uploaded file " + fileName(file), ex);
        }
    }
}
