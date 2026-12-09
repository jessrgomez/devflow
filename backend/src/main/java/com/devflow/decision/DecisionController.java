package com.devflow.decision;

import com.devflow.common.Versions;
import com.devflow.decision.DecisionResponses.Decision;
import com.devflow.decision.DecisionResponses.DecisionList;
import com.devflow.decision.DecisionResponses.DecisionRequest;
import com.devflow.decision.DecisionResponses.StatusRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** decisionService.js: the Project Decision Log (DecisionService has the rules). */
@RestController
@RequestMapping("/api")
public class DecisionController {

    private final DecisionService decisions;

    public DecisionController(DecisionService decisions) {
        this.decisions = decisions;
    }

    /** The project's decisions; status may list several (status=active,superseded). */
    @GetMapping("/projects/{projectId}/decisions")
    public DecisionList list(@PathVariable String projectId, @RequestParam(required = false) String q,
            @RequestParam(required = false) String status, @RequestParam(required = false) String source,
            @RequestParam(required = false) String meetingId, @RequestParam(required = false) String from,
            @RequestParam(required = false) String to) {
        return decisions.list(projectId, new DecisionService.Filters(q, status, source, meetingId, from, to));
    }

    @PostMapping("/projects/{projectId}/decisions")
    @ResponseStatus(HttpStatus.CREATED)
    public Decision create(@PathVariable String projectId, @RequestBody(required = false) DecisionRequest request) {
        return decisions.create(projectId, request);
    }

    @GetMapping("/decisions/{decisionId}")
    public Decision get(@PathVariable String decisionId) {
        return decisions.get(decisionId);
    }

    @PutMapping("/decisions/{decisionId}")
    public Decision update(@PathVariable String decisionId, @RequestBody(required = false) DecisionRequest request,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        return decisions.update(decisionId, request, Versions.fromIfMatch(ifMatch));
    }

    @PostMapping("/decisions/{decisionId}/status")
    public Decision changeStatus(@PathVariable String decisionId, @RequestBody(required = false) StatusRequest request,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        return decisions.changeStatus(decisionId, request, Versions.fromIfMatch(ifMatch));
    }
}
