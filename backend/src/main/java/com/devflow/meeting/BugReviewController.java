package com.devflow.meeting;

import com.devflow.common.Versions;
import com.devflow.meeting.BugReviewResponses.BugReview;
import com.devflow.meeting.BugReviewResponses.DecisionRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * meetingWorkflowService.js: a Bug Review's bugs and decisions (BugReviewService). Bugs are added to
 * the review by linking them to the meeting (POST /api/meetings/{id}/work-items).
 */
@RestController
@RequestMapping("/api")
public class BugReviewController {

    private final BugReviewService reviews;

    public BugReviewController(BugReviewService reviews) {
        this.reviews = reviews;
    }

    @GetMapping("/meetings/{meetingId}/bug-review")
    public BugReview get(@PathVariable String meetingId) {
        return reviews.get(meetingId);
    }

    /** If-Match (optional): the decision's version. */
    @PutMapping("/meetings/{meetingId}/bug-review/{taskId}/decision")
    public BugReview decide(@PathVariable String meetingId, @PathVariable String taskId,
            @RequestBody DecisionRequest request, @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        return reviews.decide(meetingId, taskId, request, Versions.fromIfMatch(ifMatch));
    }

    /** If-Match (optional): the decision's version the approver saw. */
    @PostMapping("/meetings/{meetingId}/bug-review/{taskId}/decision/approve")
    public BugReview approve(@PathVariable String meetingId, @PathVariable String taskId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        return reviews.approve(meetingId, taskId, Versions.fromIfMatch(ifMatch));
    }

    @PostMapping("/meetings/{meetingId}/bug-review/{taskId}/decision/apply")
    public BugReview apply(@PathVariable String meetingId, @PathVariable String taskId) {
        return reviews.apply(meetingId, taskId);
    }
}
