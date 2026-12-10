package com.devflow.meeting;

import com.devflow.meeting.MeetingHistoryResponses.HistoryPage;
import com.devflow.meeting.MeetingHistoryResponses.PastPage;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** A meeting's history and a project's past meetings (MeetingHistoryService). */
@RestController
@RequestMapping("/api")
public class MeetingHistoryController {

    private final MeetingHistoryService history;

    public MeetingHistoryController(MeetingHistoryService history) {
        this.history = history;
    }

    /** Newest first; {@code limit} is 1 to 100; {@code before}: the previous page's nextCursor. */
    @GetMapping("/meetings/{meetingId}/history")
    public HistoryPage history(@PathVariable String meetingId, @RequestParam(required = false) String before,
            @RequestParam(defaultValue = "" + MeetingHistoryService.DEFAULT_LIMIT) int limit) {
        return history.history(meetingId, before, limit);
    }

    /** Occurrences that are over in the 30 days before {@code before} (an ISO instant; default: now). */
    @GetMapping("/projects/{projectId}/meetings/past")
    public PastPage past(@PathVariable String projectId, @RequestParam(required = false) String before) {
        return history.past(projectId, before);
    }
}
