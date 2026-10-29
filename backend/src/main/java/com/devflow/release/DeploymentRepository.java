package com.devflow.release;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DeploymentRepository extends JpaRepository<Deployment, String> {

    List<Deployment> findByProjectIdOrderByDeployedAtDesc(String projectId);
}
