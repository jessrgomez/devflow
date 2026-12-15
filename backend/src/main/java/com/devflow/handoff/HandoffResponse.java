package com.devflow.handoff;

import java.time.Instant;

public record HandoffResponse(String taskId, String projectId, String whatChanged, String howToTest,
        String environment, String notes, String writtenById, Instant writtenAt) {

    public static HandoffResponse from(TaskHandoff handoff) {
        return new HandoffResponse(handoff.getTaskId(), handoff.getProjectId(), handoff.getWhatChanged(),
                handoff.getHowToTest(), handoff.getEnvironment(), handoff.getNotes(), handoff.getWrittenById(),
                handoff.getWrittenAt());
    }
}
