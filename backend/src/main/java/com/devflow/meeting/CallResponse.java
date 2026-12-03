package com.devflow.meeting;

import java.time.Instant;

/** A call that was started: who, when, and the link it was started on (the project's call link then). */
public record CallResponse(String id, String projectId, String startedBy, String startedByName, String url,
        Instant startedAt) {

    static CallResponse from(ProjectCall call, String startedByName) {
        return new CallResponse(call.getId(), call.getProjectId(), call.getStartedBy(), startedByName, call.getUrl(),
                call.getStartedAt());
    }
}
