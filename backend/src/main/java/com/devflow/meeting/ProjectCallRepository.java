package com.devflow.meeting;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectCallRepository extends JpaRepository<ProjectCall, String> {

    Optional<ProjectCall> findFirstByProjectIdOrderByStartedAtDesc(String projectId);
}
