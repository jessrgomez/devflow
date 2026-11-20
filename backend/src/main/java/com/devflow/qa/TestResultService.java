package com.devflow.qa;

import com.devflow.activity.ActivityService;
import com.devflow.auth.AccessPolicy;
import com.devflow.auth.ProjectPermission;
import com.devflow.bug.BugService;
import com.devflow.common.ConflictException;
import com.devflow.common.CurrentUser;
import com.devflow.common.FieldErrors;
import com.devflow.common.ForbiddenException;
import com.devflow.common.Ids;
import com.devflow.common.NotFoundException;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.common.ValidationException;
import com.devflow.live.LiveUpdates;
import com.devflow.project.Project;
import com.devflow.project.ProjectService;
import com.devflow.qa.TestResultResponse.EvidenceResponse;
import com.devflow.task.Task;
import com.devflow.task.TaskMeta;
import com.devflow.task.TaskRequest;
import com.devflow.task.TaskResponse;
import com.devflow.task.TaskService;
import com.devflow.task.TaskValidator;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * Test results with their evidence, and the bug handoff done in the same step:
 *   failed + handoff 'create'  creates a bug task from the test case
 *   failed + handoff 'link'    links an existing bug (and can reopen it if it was In QA or Done)
 *   passed after a failure     a retest: keeps the bug reference and can close the bug
 * All of it is saved in one transaction, so a failure leaves nothing half done.
 */
@Service
public class TestResultService {

    /** { result, bugTask }; bugTask is the created, linked or updated bug, or null. */
    public record RecordedResult(TestResultResponse result, TaskResponse bugTask) {
    }

    /** Counts by each case's newest result (dashboard QA panel). */
    public record QaSummary(int passed, int failed, int blocked, int notRun, Instant lastRunAt) {
    }

    /** A result that found, retested or reopened a bug, with the test case it ran (the bug page's QA panel). */
    public record BugTestResult(TestResultResponse result, String testCaseKey, String testCaseTitle) {
    }

    /** An evidence file's bytes with what the download needs to send them. */
    public record EvidenceDownload(String name, String contentType, byte[] content) {
    }

    private static final String NOTES_FIELD = "notes";
    private static final int NOTES_MAX = 2000;

    private final TestCaseRepository testCases;
    private final TestResultRepository results;
    private final EvidenceRepository evidence;
    private final EvidenceFileRepository evidenceFiles;
    private final ProjectService projects;
    private final TaskService tasks;
    private final ActivityService activity;
    private final CurrentUser currentUser;
    private final TimeSource time;
    private final AccessPolicy access;
    private final LiveUpdates live;
    private final BugService bugs;

    public TestResultService(TestCaseRepository testCases, TestResultRepository results, EvidenceRepository evidence,
            EvidenceFileRepository evidenceFiles, ProjectService projects, TaskService tasks,
            ActivityService activity, CurrentUser currentUser, TimeSource time, AccessPolicy access, LiveUpdates live,
            BugService bugs) {
        this.testCases = testCases;
        this.results = results;
        this.evidence = evidence;
        this.evidenceFiles = evidenceFiles;
        this.projects = projects;
        this.tasks = tasks;
        this.activity = activity;
        this.currentUser = currentUser;
        this.time = time;
        this.access = access;
        this.live = live;
        this.bugs = bugs;
    }

    /**
     * The project's results, oldest first, with their evidence; which bug a failure was handed to
     * only for those who can see the project's Issues & Bugs.
     */
    @Transactional(readOnly = true)
    public List<TestResultResponse> listForProject(String projectId) {
        Project project = projects.requireVisible(projectId, ProjectPermission.VIEW_QA);
        boolean seesBugs = access.canViewModule(project, ProjectPermission.VIEW_BUGS);
        List<TestResult> projectResults = results.findByProjectIdOrderByExecutedAtAsc(projectId);
        Map<String, List<EvidenceResponse>> evidenceByResult = evidenceFor(
                projectResults.stream().map(TestResult::getId).toList());
        return projectResults.stream()
                .map(result -> TestResultResponse.from(result,
                        evidenceByResult.getOrDefault(result.getId(), List.of())))
                .map(response -> seesBugs ? response : response.withoutBug())
                .toList();
    }

    /** The results that refer to this bug, oldest first, with their evidence. */
    @Transactional(readOnly = true)
    public List<BugTestResult> listForBug(String taskId) {
        Task bug = tasks.requireVisible(taskId);
        projects.requireVisible(bug.getProjectId(), ProjectPermission.VIEW_QA);
        if (TaskMeta.BUG.equals(bug.getType())) {
            projects.requireVisible(bug.getProjectId(), ProjectPermission.VIEW_BUGS);
        }
        List<TestResult> bugResults = results.findByBugTaskIdOrderByExecutedAtAsc(bug.getId());
        Map<String, List<EvidenceResponse>> evidenceByResult = evidenceFor(
                bugResults.stream().map(TestResult::getId).toList());
        Map<String, TestCase> cases = testCases.findAllById(
                bugResults.stream().map(TestResult::getTestCaseId).distinct().toList()).stream()
                .collect(Collectors.toMap(TestCase::getId, testCase -> testCase));
        return bugResults.stream()
                .map(result -> {
                    TestCase testCase = cases.get(result.getTestCaseId());
                    return new BugTestResult(TestResultResponse.from(result,
                            evidenceByResult.getOrDefault(result.getId(), List.of())),
                            testCase == null ? null : testCase.getKey(),
                            testCase == null ? null : testCase.getTitle());
                })
                .toList();
    }

    /** Null when nothing has been run yet. */
    @Transactional(readOnly = true)
    public QaSummary summarize(String projectId) {
        projects.requireVisible(projectId, ProjectPermission.VIEW_QA);
        List<TestResultRepository.ResultState> states = results.findStatesByProjectId(projectId);
        if (states.isEmpty()) {
            return null;
        }
        Map<String, TestResultRepository.ResultState> newest = new HashMap<>();
        for (TestResultRepository.ResultState state : states) {
            newest.merge(state.testCaseId(), state,
                    (a, b) -> b.executedAt().isAfter(a.executedAt()) ? b : a);
        }
        int passed = 0;
        int failed = 0;
        int blocked = 0;
        int notRun = 0;
        for (TestCase testCase : testCases.findByProjectIdOrderByNumberAsc(projectId)) {
            TestResultRepository.ResultState state = newest.get(testCase.getId());
            switch (state == null ? "" : state.status()) {
                case QaMeta.PASSED -> passed++;
                case QaMeta.FAILED -> failed++;
                case QaMeta.BLOCKED -> blocked++;
                default -> notRun++;
            }
        }
        Instant lastRunAt = states.stream().map(TestResultRepository.ResultState::executedAt)
                .max(Instant::compareTo).orElseThrow();
        return new QaSummary(passed, failed, blocked, notRun, lastRunAt);
    }

    @Transactional
    public RecordedResult record(String testCaseId, TestResultRequest request, List<MultipartFile> files) {
        TestCase testCase = testCases.findByIdForUpdate(testCaseId)
                .orElseThrow(() -> new NotFoundException("This test case no longer exists."));
        Project project = projects.require(testCase.getProjectId());
        access.require(project, ProjectPermission.RUN_QA, TestCaseService.QA_MESSAGE);
        requireUnchanged(testCase, request.expectedTestCaseUpdatedAt());

        String status = request.status();
        String notes = Text.trim(request.notes());
        List<MultipartFile> uploads = files == null ? List.of()
                : files.stream().filter(file -> !file.isEmpty() || hasName(file)).toList();
        List<TestResultRequest.Link> links = request.links() == null ? List.of()
                : request.links().stream().filter(Objects::nonNull).toList();
        TestResultRequest.Handoff handoff = QaMeta.FAILED.equals(status) ? request.handoff() : null;

        FieldErrors errors = new FieldErrors();
        validateResult(errors, status, notes);
        List<String> linkUrls = validateEvidence(errors, uploads, links);
        Task linkedBug = validateHandoff(errors, handoff, project);
        errors.throwIfAny();

        TestResult previous = results.findFirstByTestCaseIdOrderByExecutedAtDesc(testCase.getId()).orElse(null);
        boolean isRetest = previous != null && QaMeta.FAILED.equals(previous.getStatus());
        Task bugTask = null;

        if (handoff != null && "create".equals(handoff.type())) {
            bugTask = tasks.createTask(project.getId(), new TaskRequest(handoff.title(),
                    BugReport.describe(testCase, notes, linkUrls, uploads.size()), TaskMeta.BUG, TaskMeta.TODO,
                    handoff.priority(), handoff.assigneeId(), null, null));
            bugs.describeFromTest(bugTask, BugReport.steps(testCase), BugReport.expected(testCase), notes);
        } else if (handoff != null) {
            bugTask = linkedBug;
            if (Boolean.TRUE.equals(handoff.reopen()) && QaMeta.FIX_READY_STATUSES.contains(bugTask.getStatus())) {
                bugs.sendBackFromTest(bugTask, "Failed again in " + testCase.getKey() + ": " + notes, "handoff.reopen");
            }
        } else if (QaMeta.PASSED.equals(status) && isRetest && previous.getBugTaskId() != null) {
            bugTask = tasks.require(previous.getBugTaskId());
            if (Boolean.TRUE.equals(request.closeBug())) {
                bugs.verifyFromTest(bugTask, "Retest of " + testCase.getKey() + " passed.", "closeBug");
            }
        }

        TestResult result = new TestResult(Ids.newId("r"), testCase, status, notes,
                bugTask == null ? null : bugTask.getId(), isRetest ? previous.getId() : null, currentUser.id(),
                executedAfter(previous));
        results.save(result);
        List<EvidenceResponse> savedEvidence = saveEvidence(result.getId(), uploads, links, linkUrls);

        String label = QaMeta.RESULT_LABELS.get(status).toLowerCase(Locale.ROOT);
        activity.record(project.getId(), "test_" + status, "marked", testCase.getKey(),
                "as " + label + (isRetest ? " on retest" : "") + (bugTask == null ? "" : " (" + bugTask.getKey() + ")"));

        TestResultResponse saved = TestResultResponse.from(result, savedEvidence);
        live.testResultSaved(saved);
        // The bug handed over (or verified by a retest): only for those who can see Issues & Bugs.
        return new RecordedResult(saved,
                bugTask == null || !access.has(project, ProjectPermission.VIEW_BUGS) ? null : TaskResponse.from(bugTask));
    }

    /**
     * With expectedTestCaseUpdatedAt (the case as the client last saw it, e.g. a result recorded
     * offline), refuses the result when the case has been changed since: 409 version_conflict with the
     * case as the list shows it now. Compared to the millisecond, the precision of the times sent out.
     */
    private static void requireUnchanged(TestCase testCase, String expectedUpdatedAt) {
        if (expectedUpdatedAt == null || expectedUpdatedAt.isBlank()) {
            return;
        }
        Instant expected;
        try {
            expected = Instant.parse(expectedUpdatedAt.trim()).truncatedTo(ChronoUnit.MILLIS);
        } catch (DateTimeParseException ex) {
            throw ValidationException.of("expectedTestCaseUpdatedAt",
                    "expectedTestCaseUpdatedAt must be the test case's updatedAt, like 2026-11-18T09:30:00.000Z.");
        }
        if (!expected.equals(testCase.getUpdatedAt().truncatedTo(ChronoUnit.MILLIS))) {
            throw ConflictException.outdated(testCase.getKey() + " was changed after you opened it, so this result"
                    + " wasn’t saved. Check the test case, then record the result again.",
                    TestCaseResponse.from(testCase));
        }
    }

    @Transactional(readOnly = true)
    public EvidenceDownload download(String evidenceId) {
        Evidence item = evidence.findById(evidenceId)
                .filter(found -> Evidence.FILE.equals(found.getType()))
                .orElseThrow(() -> new NotFoundException("This file no longer exists."));
        TestResult result = results.findById(item.getResultId())
                .orElseThrow(() -> new NotFoundException("This file no longer exists."));
        projects.requireVisible(result.getProjectId(), ProjectPermission.VIEW_QA);
        EvidenceFile file = evidenceFiles.findById(evidenceId)
                .orElseThrow(() -> new NotFoundException("This file no longer exists."));
        return new EvidenceDownload(item.getName(), item.getContentType(), file.getContent());
    }

    private static void validateResult(FieldErrors errors, String status, String notes) {
        if (status == null || !QaMeta.RESULT_LABELS.containsKey(status)) {
            errors.add("status", "Choose a result.");
        }
        if (QaMeta.FAILED.equals(status) && notes.isEmpty()) {
            errors.add(NOTES_FIELD, "Describe what happened instead of the expected result.");
        } else if (QaMeta.BLOCKED.equals(status) && notes.isEmpty()) {
            errors.add(NOTES_FIELD, "Describe what is blocking this test.");
        } else if (notes.length() > NOTES_MAX) {
            errors.add(NOTES_FIELD, "Keep this under " + NOTES_MAX + " characters (now " + notes.length() + ").");
        }
    }

    /** Checks the files and links; returns the links' URLs as they will be stored. */
    private static List<String> validateEvidence(FieldErrors errors, List<MultipartFile> uploads,
            List<TestResultRequest.Link> links) {
        if (uploads.size() + links.size() > EvidenceRules.MAX_ITEMS) {
            errors.add("evidence", "A result can have up to " + EvidenceRules.MAX_ITEMS + " evidence items.");
        }
        for (int i = 0; i < uploads.size(); i++) {
            String problem = EvidenceRules.checkFile(fileName(uploads.get(i)), uploads.get(i).getSize());
            if (problem != null) {
                errors.add("files." + i, problem);
            }
        }
        List<String> urls = new ArrayList<>();
        for (int i = 0; i < links.size(); i++) {
            EvidenceRules.ParsedLink link = EvidenceRules.parseLink(Text.trim(links.get(i).url()));
            if (link.error() != null) {
                errors.add("links." + i + ".url", link.error());
            }
            urls.add(link.url());
        }
        return urls;
    }

    /** Checks the bug handoff of a failed result; returns the bug to link, if that is the handoff. */
    private Task validateHandoff(FieldErrors errors, TestResultRequest.Handoff handoff, Project project) {
        if (handoff == null) {
            return null;
        }
        if ("create".equals(handoff.type())) {
            String title = Text.trim(handoff.title());
            if (title.isEmpty()) {
                errors.add("handoff.title", "Enter a title for the bug.");
            } else if (title.length() < TaskValidator.TITLE_MIN) {
                errors.add("handoff.title", "Use at least " + TaskValidator.TITLE_MIN + " characters.");
            } else if (title.length() > TaskValidator.TITLE_MAX) {
                errors.add("handoff.title", "Keep the title under " + TaskValidator.TITLE_MAX + " characters (now "
                        + title.length() + ").");
            }
            if (handoff.priority() == null || !TaskMeta.PRIORITIES.contains(handoff.priority())) {
                errors.add("handoff.priority", "Choose a priority.");
            }
            String assigneeId = Text.trimToNull(handoff.assigneeId());
            if (assigneeId != null && !project.hasMember(assigneeId)) {
                errors.add("handoff.assigneeId", "Choose someone on this project.");
            } else if (assigneeId != null && !assigneeId.equals(currentUser.id())
                    && !access.has(project, ProjectPermission.ASSIGN_BUGS)) {
                throw new ForbiddenException(TaskService.ASSIGN_MESSAGE);
            }
            return null;
        }
        if ("link".equals(handoff.type())) {
            String taskId = Text.trimToNull(handoff.taskId());
            if (taskId == null) {
                errors.add("handoff.taskId", "Choose the bug to link.");
                return null;
            }
            Task bug = tasks.find(taskId)
                    .filter(task -> task.getProjectId().equals(project.getId()) && TaskMeta.BUG.equals(task.getType()))
                    .orElse(null);
            if (bug == null) {
                errors.add("handoff.taskId", "Choose a bug in this project.");
            } else {
                access.requireModule(project, ProjectPermission.VIEW_BUGS); // linking reads the bug back
            }
            return bug;
        }
        errors.add("handoff.type", "Choose how to hand the failure to developers.");
        return null;
    }

    /** Now, or just after the previous run, so a case's newest result is never ambiguous. */
    private Instant executedAfter(TestResult previous) {
        Instant now = time.now();
        if (previous != null && !now.isAfter(previous.getExecutedAt())) {
            return previous.getExecutedAt().plusMillis(1);
        }
        return now;
    }

    /** Files first, then links, in the order they were added. */
    private List<EvidenceResponse> saveEvidence(String resultId, List<MultipartFile> uploads,
            List<TestResultRequest.Link> links, List<String> linkUrls) {
        List<Evidence> saved = new ArrayList<>();
        int position = 0;
        for (MultipartFile upload : uploads) {
            String name = fileName(upload);
            Evidence item = Evidence.file(Ids.newId("ev"), resultId, position++, name,
                    EvidenceRules.CONTENT_TYPES.get(EvidenceRules.extension(name)), upload.getSize());
            saved.add(evidence.save(item));
            evidenceFiles.save(new EvidenceFile(item.getId(), bytesOf(upload)));
        }
        for (int i = 0; i < links.size(); i++) {
            String url = linkUrls.get(i);
            String name = Text.trimToNull(links.get(i).name());
            Evidence item = Evidence.link(Ids.newId("ev"), resultId, position++,
                    name == null ? EvidenceRules.describeLink(url) : Text.truncate(name, EvidenceRules.NAME_MAX), url);
            saved.add(evidence.save(item));
        }
        return saved.stream().map(TestResultService::toResponse).toList();
    }

    private Map<String, List<EvidenceResponse>> evidenceFor(List<String> resultIds) {
        if (resultIds.isEmpty()) {
            return Map.of();
        }
        return evidence.findByResultIdInOrderByPositionAsc(resultIds).stream()
                .collect(Collectors.groupingBy(Evidence::getResultId,
                        Collectors.mapping(TestResultService::toResponse, Collectors.toList())));
    }

    /** A file's url is where it can be downloaded, on the address the client called. */
    private static EvidenceResponse toResponse(Evidence item) {
        String url = Evidence.FILE.equals(item.getType())
                ? ServletUriComponentsBuilder.fromCurrentContextPath()
                        .path("/api/evidence/{id}/content").buildAndExpand(item.getId()).toUriString()
                : item.getUrl();
        return new EvidenceResponse(item.getId(), item.getType(), item.getName(), url, item.getContentType(),
                item.getSize());
    }

    /** The file's name without any folder some browsers include. */
    private static String fileName(MultipartFile file) {
        String name = Objects.requireNonNullElse(file.getOriginalFilename(), "");
        return name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
    }

    private static boolean hasName(MultipartFile file) {
        return !fileName(file).isEmpty();
    }

    private static byte[] bytesOf(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException ex) {
            throw new UncheckedIOException("Could not read the uploaded file " + fileName(file), ex);
        }
    }
}
