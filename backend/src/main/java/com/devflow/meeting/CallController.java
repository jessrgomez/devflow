package com.devflow.meeting;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** meetingService.js: starting a call on the project's call link. */
@RestController
@RequestMapping("/api/projects/{projectId}/calls")
public class CallController {

    private final CallService calls;

    public CallController(CallService calls) {
        this.calls = calls;
    }

    /** 201 with the call; 409 without a call link; 429 (Retry-After) within 3 minutes of the last start. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CallResponse start(@PathVariable String projectId) {
        return calls.start(projectId);
    }

    /** The project's last call, or 204 when nobody has started one. */
    @GetMapping("/latest")
    public ResponseEntity<CallResponse> latest(@PathVariable String projectId) {
        return calls.latest(projectId).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }
}
