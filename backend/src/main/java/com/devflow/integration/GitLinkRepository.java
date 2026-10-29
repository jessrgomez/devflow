package com.devflow.integration;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GitLinkRepository extends JpaRepository<GitLink, String> {

    List<GitLink> findByProjectIdOrderByUpdatedAtDesc(String projectId);

    List<GitLink> findByTaskIdOrderByUpdatedAtDesc(String taskId);

    Optional<GitLink> findByTaskIdAndKindAndRepositoryAndExternalId(String taskId, String kind, String repository,
            String externalId);
}
