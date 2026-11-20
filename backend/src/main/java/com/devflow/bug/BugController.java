package com.devflow.bug;

import com.devflow.bug.BugResponses.BugEventResponse;
import com.devflow.bug.BugResponses.BugPage;
import com.devflow.bug.BugResponses.BugResponse;
import com.devflow.common.InlineFiles;
import com.devflow.common.PatchBody;
import com.devflow.common.Versions;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** bugService.js. Bugs are addressed by key (WEB-145). */
@RestController
@RequestMapping("/api")
public class BugController {

    private final BugService bugs;

    public BugController(BugService bugs) {
        this.bugs = bugs;
    }

    /** projectId is a project's id, or "all". */
    @GetMapping("/bugs")
    public BugPage list(@RequestParam(required = false) String projectId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String priority,
            @RequestParam(required = false) String assigneeId,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return bugs.list(projectId, q, status, severity, priority, assigneeId, sort, page, size);
    }

    @PostMapping("/projects/{projectId}/bugs")
    @ResponseStatus(HttpStatus.CREATED)
    public BugResponse create(@PathVariable String projectId, @RequestBody BugRequest request) {
        return bugs.create(projectId, request);
    }

    @GetMapping("/bugs/{key}")
    public BugResponse get(@PathVariable String key) {
        return bugs.get(key);
    }

    /** If-Match (optional): the bug's version the change was made from; outdated -> 409 version_conflict. */
    @PatchMapping("/bugs/{key}")
    public BugResponse update(@PathVariable String key, @RequestBody Map<String, Object> changes,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        return bugs.update(key, new PatchBody(changes), Versions.fromIfMatch(ifMatch));
    }

    /** If-Match (optional), as for PATCH. */
    @PostMapping("/bugs/{key}/transitions")
    public BugResponse transition(@PathVariable String key, @RequestBody TransitionRequest request,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        return bugs.transition(key, request, Versions.fromIfMatch(ifMatch));
    }

    @GetMapping("/bugs/{key}/history")
    public List<BugEventResponse> history(@PathVariable String key) {
        return bugs.history(key);
    }

    /** Multipart: one "files" part per file. */
    @PostMapping(path = "/bugs/{key}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public BugResponse attach(@PathVariable String key,
            @RequestPart(name = "files", required = false) List<MultipartFile> files) {
        return bugs.attach(key, files);
    }

    @GetMapping("/bug-attachments/{attachmentId}/content")
    public ResponseEntity<byte[]> download(@PathVariable String attachmentId) {
        BugService.AttachmentDownload file = bugs.download(attachmentId);
        return InlineFiles.response(file.name(), file.contentType(), file.content());
    }
}
