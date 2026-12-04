package com.devflow.meeting;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** meetingService.js: the tasks, stories and bugs linked to a meeting, and a task's meetings. */
@RestController
@RequestMapping("/api")
public class MeetingWorkItemsController {

    private final MeetingWorkItemsService workItems;

    public MeetingWorkItemsController(MeetingWorkItemsService workItems) {
        this.workItems = workItems;
    }

    @GetMapping("/meetings/{meetingId}/work-items")
    public List<WorkItemResponse> list(@PathVariable String meetingId) {
        return workItems.list(meetingId);
    }

    /** Links { taskIds }; returns the meeting's list as it is now. */
    @PostMapping("/meetings/{meetingId}/work-items")
    public List<WorkItemResponse> link(@PathVariable String meetingId, @RequestBody WorkItemsRequest request) {
        return workItems.link(meetingId, request);
    }

    @DeleteMapping("/meetings/{meetingId}/work-items/{taskId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unlink(@PathVariable String meetingId, @PathVariable String taskId) {
        workItems.unlink(meetingId, taskId);
    }

    @GetMapping("/tasks/{taskId}/meetings")
    public List<MeetingResponse> meetingsFor(@PathVariable String taskId) {
        return workItems.meetingsFor(taskId);
    }
}
