package com.devflow.meeting;

import com.devflow.meeting.SprintReviewResponses.ApprovalRequest;
import com.devflow.meeting.SprintReviewResponses.AssessmentRequest;
import com.devflow.meeting.SprintReviewResponses.SprintReview;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** meetingWorkflowService.js: a Sprint Review's sprint facts and release readiness (SprintReviewService). */
@RestController
@RequestMapping("/api")
public class SprintReviewController {

    private final SprintReviewService reviews;

    public SprintReviewController(SprintReviewService reviews) {
        this.reviews = reviews;
    }

    @GetMapping("/meetings/{meetingId}/sprint-review")
    public SprintReview get(@PathVariable String meetingId) {
        return reviews.get(meetingId);
    }

    @PostMapping("/meetings/{meetingId}/sprint-review/assessments")
    public SprintReview assess(@PathVariable String meetingId, @RequestBody AssessmentRequest request) {
        return reviews.assess(meetingId, request);
    }

    @PostMapping("/meetings/{meetingId}/sprint-review/assessments/{assessmentId}/approve")
    public SprintReview approve(@PathVariable String meetingId, @PathVariable String assessmentId,
            @RequestBody(required = false) ApprovalRequest request) {
        return reviews.approve(meetingId, assessmentId, request);
    }
}
