package com.devflow.release;

import java.time.Instant;
import java.time.LocalDate;

public record ReleaseResponse(String id, String projectId, String version, String name, String description,
        LocalDate targetDate, String status, Instant releasedAt, String releasedById, String createdById,
        Instant createdAt, Instant updatedAt) {

    public static ReleaseResponse from(Release release) {
        return new ReleaseResponse(release.getId(), release.getProjectId(), release.getVersion(), release.getName(),
                release.getDescription(), release.getTargetDate(), release.getStatus(), release.getReleasedAt(),
                release.getReleasedById(), release.getCreatedById(), release.getCreatedAt(), release.getUpdatedAt());
    }
}
