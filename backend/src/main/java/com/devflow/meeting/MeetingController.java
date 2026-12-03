package com.devflow.meeting;

import com.devflow.common.PatchBody;
import com.devflow.common.Versions;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** meetingService.js: scheduled meetings. */
@RestController
@RequestMapping("/api")
public class MeetingController {

    private final MeetingService meetings;

    public MeetingController(MeetingService meetings) {
        this.meetings = meetings;
    }

    /** from, to: ISO instants (default: the next 14 days; at most 62 days). */
    @GetMapping("/projects/{projectId}/meetings")
    public List<MeetingResponse> list(@PathVariable String projectId,
            @RequestParam(required = false) String from, @RequestParam(required = false) String to) {
        return meetings.list(projectId, from, to);
    }

    @PostMapping("/projects/{projectId}/meetings")
    @ResponseStatus(HttpStatus.CREATED)
    public MeetingResponse create(@PathVariable String projectId, @RequestBody MeetingRequest request) {
        return meetings.create(projectId, request);
    }

    /** Your meetings across projects; from, to: ISO instants (default: the next 24 hours; at most 14 days). */
    @GetMapping("/meetings/upcoming")
    public List<MeetingResponse> upcoming(@RequestParam(required = false) String from,
            @RequestParam(required = false) String to) {
        return meetings.upcoming(from, to);
    }

    @GetMapping("/meetings/{meetingId}")
    public MeetingResponse get(@PathVariable String meetingId) {
        return meetings.get(meetingId);
    }

    /** If-Match (optional): the meeting's version the change was made from; outdated -> 409 version_conflict. */
    @PatchMapping("/meetings/{meetingId}")
    public MeetingResponse update(@PathVariable String meetingId, @RequestBody Map<String, Object> changes,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        return meetings.update(meetingId, new PatchBody(changes), Versions.fromIfMatch(ifMatch));
    }

    /** Cancels every occurrence. If-Match (optional), as for PATCH. */
    @PostMapping("/meetings/{meetingId}/cancel")
    public MeetingResponse cancel(@PathVariable String meetingId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        return meetings.cancel(meetingId, Versions.fromIfMatch(ifMatch));
    }
}
