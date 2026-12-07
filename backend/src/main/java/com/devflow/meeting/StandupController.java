package com.devflow.meeting;

import com.devflow.common.PatchBody;
import com.devflow.common.Versions;
import com.devflow.meeting.StandupResponses.BlockerRequest;
import com.devflow.meeting.StandupResponses.Standup;
import com.devflow.meeting.StandupResponses.UpdateRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** meetingWorkflowService.js: a Daily Standup's updates, blockers and summary (StandupService). */
@RestController
@RequestMapping("/api")
public class StandupController {

    private final StandupService standups;

    public StandupController(StandupService standups) {
        this.standups = standups;
    }

    /** date: 2026-12-07 (default: the standup's latest day up to today). */
    @GetMapping("/meetings/{meetingId}/standup")
    public Standup get(@PathVariable String meetingId, @RequestParam(required = false) String date) {
        return standups.get(meetingId, date);
    }

    /** Posts or edits your own update for the day. If-Match (optional): the update's version. */
    @PutMapping("/meetings/{meetingId}/standup/{date}/mine")
    public Standup saveMine(@PathVariable String meetingId, @PathVariable String date,
            @RequestBody UpdateRequest request, @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        return standups.saveMine(meetingId, date, request, Versions.fromIfMatch(ifMatch));
    }

    @PostMapping("/meetings/{meetingId}/standup/{date}/blockers")
    public Standup addBlocker(@PathVariable String meetingId, @PathVariable String date,
            @RequestBody BlockerRequest request) {
        return standups.addBlocker(meetingId, date, request);
    }

    /** If-Match (optional): the blocker's version. Returns the standup day the blocker was reported on. */
    @PatchMapping("/standup-blockers/{blockerId}")
    public Standup updateBlocker(@PathVariable String blockerId, @RequestBody Map<String, Object> changes,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        return standups.updateBlocker(blockerId, new PatchBody(changes), Versions.fromIfMatch(ifMatch));
    }
}
