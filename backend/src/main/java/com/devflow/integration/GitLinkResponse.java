package com.devflow.integration;

import java.time.Instant;

/** state is null for commits; open | merged | closed for pull requests. */
public record GitLinkResponse(String id, String taskId, String projectId, String kind, String repository,
        String externalId, String title, String url, String author, String state, Instant createdAt,
        Instant updatedAt) {

    static GitLinkResponse from(GitLink link) {
        return new GitLinkResponse(link.getId(), link.getTaskId(), link.getProjectId(), link.getKind(),
                link.getRepository(), link.getExternalId(), link.getTitle(), link.getUrl(), link.getAuthor(),
                link.getState(), link.getCreatedAt(), link.getUpdatedAt());
    }
}
