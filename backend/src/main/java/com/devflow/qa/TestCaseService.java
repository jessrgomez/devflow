package com.devflow.qa;

import com.devflow.activity.ActivityService;
import com.devflow.auth.AccessPolicy;
import com.devflow.auth.ProjectPermission;
import com.devflow.common.CurrentUser;
import com.devflow.common.Ids;
import com.devflow.common.NotFoundException;
import com.devflow.common.PatchBody;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.common.ValidationException;
import com.devflow.live.LiveUpdates;
import com.devflow.project.ProjectService;
import com.devflow.task.Task;
import com.devflow.task.TaskRepository;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Test cases: numbering (TC-342 -> TC-343), validation and the activity feed entries. */
@Service
public class TestCaseService {

    /** Shown to people whose project role doesn’t include QA (see ProjectPermissions). */
    public static final String QA_MESSAGE = "Only the project’s QA Engineers, Team Lead, Tech Lead and members without a project role can write and run tests.";

    private final TestCaseRepository testCases;
    private final TaskRepository tasks;
    private final ProjectService projects;
    private final ActivityService activity;
    private final CurrentUser currentUser;
    private final TimeSource time;
    private final AccessPolicy access;
    private final LiveUpdates live;

    public TestCaseService(TestCaseRepository testCases, TaskRepository tasks, ProjectService projects,
            ActivityService activity, CurrentUser currentUser, TimeSource time, AccessPolicy access, LiveUpdates live) {
        this.testCases = testCases;
        this.tasks = tasks;
        this.projects = projects;
        this.activity = activity;
        this.currentUser = currentUser;
        this.time = time;
        this.access = access;
        this.live = live;
    }

    @Transactional(readOnly = true)
    public List<TestCaseResponse> listForProject(String projectId) {
        projects.requireVisible(projectId, ProjectPermission.VIEW_QA);
        return testCases.findByProjectIdOrderByNumberAsc(projectId).stream().map(TestCaseResponse::from).toList();
    }

    @Transactional
    public TestCaseResponse create(String projectId, TestCaseRequest request) {
        access.require(projects.requireForUpdate(projectId), ProjectPermission.CREATE_TESTS, QA_MESSAGE);
        List<TestStep> steps = request.steps() == null ? List.of()
                : request.steps().stream().map(step -> step == null ? new TestStep("", "")
                        : new TestStep(Text.trim(step.action()), Text.trim(step.expected()))).toList();
        TestCaseValidator.Values values = new TestCaseValidator.Values(Text.trim(request.title()),
                Text.trim(request.suite()), request.priority(), Text.trimToNull(request.taskId()),
                Text.trim(request.preconditions()), steps);
        TestCaseValidator.validate(values, taskIdsIn(projectId)).throwIfAny();

        int number = testCases.findMaxNumber(projectId) + 1;
        TestCase testCase = new TestCase(Ids.newId("tc"), projectId, number, currentUser.id(), time.now());
        testCase.apply(values, testCase.getCreatedAt());
        testCases.save(testCase);

        activity.record(projectId, "created", "created", testCase.getKey(), "“" + testCase.getTitle() + "”");
        TestCaseResponse saved = TestCaseResponse.from(testCase);
        live.testCaseSaved(saved);
        return saved;
    }

    /** Changes any subset of the create fields. */
    @Transactional
    public TestCaseResponse update(String testCaseId, PatchBody changes) {
        TestCase testCase = require(testCaseId);
        access.require(projects.require(testCase.getProjectId()), ProjectPermission.CREATE_TESTS, QA_MESSAGE);
        TestCaseValidator.Values values = new TestCaseValidator.Values(
                Text.trim(changes.string("title", testCase.getTitle())),
                Text.trim(changes.string("suite", testCase.getSuite())),
                changes.string("priority", testCase.getPriority()),
                Text.trimToNull(changes.string("taskId", testCase.getTaskId())),
                Text.trim(changes.string("preconditions", testCase.getPreconditions())),
                changes.objectList("steps", testCase.getSteps(), TestCaseService::stepFrom));
        TestCaseValidator.validate(values, taskIdsIn(testCase.getProjectId())).throwIfAny();

        testCase.apply(values, time.now());
        activity.record(testCase.getProjectId(), "updated", "updated", testCase.getKey(), null);
        TestCaseResponse saved = TestCaseResponse.from(testCase);
        live.testCaseSaved(saved);
        return saved;
    }

    TestCase require(String testCaseId) {
        return testCases.findById(testCaseId)
                .orElseThrow(() -> new NotFoundException("This test case no longer exists."));
    }

    private List<String> taskIdsIn(String projectId) {
        return tasks.findByProjectIdOrderByNumberAsc(projectId).stream().map(Task::getId).toList();
    }

    private static TestStep stepFrom(Map<String, Object> step) {
        Object action = step.get("action");
        Object expected = step.get("expected");
        if ((action != null && !(action instanceof String)) || (expected != null && !(expected instanceof String))) {
            throw ValidationException.of("steps", "This value has the wrong type.");
        }
        return new TestStep(Text.trim((String) action), Text.trim((String) expected));
    }
}
