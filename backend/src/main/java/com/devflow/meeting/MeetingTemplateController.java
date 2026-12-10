package com.devflow.meeting;

import com.devflow.common.Versions;
import com.devflow.meeting.MeetingTemplateResponses.Template;
import com.devflow.meeting.MeetingTemplateResponses.TemplateList;
import com.devflow.meeting.MeetingTemplateResponses.TemplateRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** meetingTemplateService.js: a project's meeting templates (MeetingTemplateService has the rules). */
@RestController
@RequestMapping("/api")
public class MeetingTemplateController {

    private final MeetingTemplateService templates;

    public MeetingTemplateController(MeetingTemplateService templates) {
        this.templates = templates;
    }

    @GetMapping("/projects/{projectId}/meeting-templates")
    public TemplateList list(@PathVariable String projectId) {
        return templates.list(projectId);
    }

    @PostMapping("/projects/{projectId}/meeting-templates")
    @ResponseStatus(HttpStatus.CREATED)
    public Template create(@PathVariable String projectId, @RequestBody(required = false) TemplateRequest request) {
        return templates.create(projectId, request);
    }

    @GetMapping("/meeting-templates/{templateId}")
    public Template get(@PathVariable String templateId) {
        return templates.get(templateId);
    }

    @PutMapping("/meeting-templates/{templateId}")
    public Template update(@PathVariable String templateId, @RequestBody(required = false) TemplateRequest request,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        return templates.update(templateId, request, Versions.fromIfMatch(ifMatch));
    }

    @DeleteMapping("/meeting-templates/{templateId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String templateId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        templates.delete(templateId, Versions.fromIfMatch(ifMatch));
    }
}
