package com.devflow.qa;

import com.devflow.common.InlineFiles;
import com.devflow.common.PatchBody;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** qaService.js, the dashboard's QA summary and evidence downloads. */
@RestController
@RequestMapping("/api")
public class QaController {

    private final TestCaseService testCases;
    private final TestResultService results;

    public QaController(TestCaseService testCases, TestResultService results) {
        this.testCases = testCases;
        this.results = results;
    }

    @GetMapping("/projects/{projectId}/test-cases")
    public List<TestCaseResponse> listTestCases(@PathVariable String projectId) {
        return testCases.listForProject(projectId);
    }

    @PostMapping("/projects/{projectId}/test-cases")
    @ResponseStatus(HttpStatus.CREATED)
    public TestCaseResponse createTestCase(@PathVariable String projectId, @RequestBody TestCaseRequest request) {
        return testCases.create(projectId, request);
    }

    @PatchMapping("/test-cases/{testCaseId}")
    public TestCaseResponse updateTestCase(@PathVariable String testCaseId, @RequestBody Map<String, Object> changes) {
        return testCases.update(testCaseId, new PatchBody(changes));
    }

    @GetMapping("/projects/{projectId}/test-results")
    public List<TestResultResponse> listResults(@PathVariable String projectId) {
        return results.listForProject(projectId);
    }

    /** Counts by each case's newest result, or 204 No Content when nothing has been run. */
    @GetMapping("/projects/{projectId}/qa/summary")
    public ResponseEntity<TestResultService.QaSummary> summary(@PathVariable String projectId) {
        TestResultService.QaSummary summary = results.summarize(projectId);
        return summary == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(summary);
    }

    /** Multipart: a "result" part (JSON, TestResultRequest) and one "files" part per evidence file. */
    @PostMapping(path = "/test-cases/{testCaseId}/results", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public TestResultService.RecordedResult recordResult(@PathVariable String testCaseId,
            @RequestPart("result") TestResultRequest result,
            @RequestPart(name = "files", required = false) List<MultipartFile> files) {
        return results.record(testCaseId, result, files);
    }

    /** The same without files, as plain JSON. */
    @PostMapping(path = "/test-cases/{testCaseId}/results", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public TestResultService.RecordedResult recordResultWithoutFiles(@PathVariable String testCaseId,
            @RequestBody TestResultRequest result) {
        return results.record(testCaseId, result, List.of());
    }

    /** Results that found, retested or reopened this bug (the bug page). */
    @GetMapping("/tasks/{taskId}/test-results")
    public List<TestResultService.BugTestResult> listForBug(@PathVariable String taskId) {
        return results.listForBug(taskId);
    }

    @GetMapping("/evidence/{evidenceId}/content")
    public ResponseEntity<byte[]> downloadEvidence(@PathVariable String evidenceId) {
        TestResultService.EvidenceDownload file = results.download(evidenceId);
        return InlineFiles.response(file.name(), file.contentType(), file.content());
    }
}
