package com.devflow.handoff;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TaskHandoffRepository extends JpaRepository<TaskHandoff, String> {

    List<TaskHandoff> findByProjectId(String projectId);
}
