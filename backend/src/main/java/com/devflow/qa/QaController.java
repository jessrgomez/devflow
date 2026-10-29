package com.devflow.qa;

import com.devflow.common.PatchBody;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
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

    /*
     * Evidence is uploaded by users, so a download can never run as a page of
     * this site: scripts are off (sandbox) and the browser must not guess another
     * type (nosniff). PDFs skip the sandbox because Chrome won't show them inside one.
     */
    private static final String EVIDENCE_CSP = "default-src 'none'; img-src 'self'; media-src 'self'; "
            + "style-src 'unsafe-inline'; sandbox";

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

    @GetMapping("/evidence/{evidenceId}/content")
    public ResponseEntity<byte[]> downloadEvidence(@PathVariable String evidenceId) {
        TestResultService.EvidenceDownload file = results.download(evidenceId);
        MediaType type = MediaType.parseMediaType(file.contentType());
        if ("text".equals(type.getType()) && type.getCharset() == null) {
            type = new MediaType(type, StandardCharsets.UTF_8);
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(type);
        headers.setContentDisposition(ContentDisposition.inline().filename(file.name(), StandardCharsets.UTF_8).build());
        headers.set("X-Content-Type-Options", "nosniff");
        if (!MediaType.APPLICATION_PDF.equalsTypeAndSubtype(type)) {
            headers.set("Content-Security-Policy", EVIDENCE_CSP);
        }
        headers.setCacheControl("private, max-age=3600");
        return new ResponseEntity<>(file.content(), headers, HttpStatus.OK);
    }
}
