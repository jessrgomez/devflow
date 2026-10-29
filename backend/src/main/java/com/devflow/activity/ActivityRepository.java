package com.devflow.activity;

import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ActivityRepository extends JpaRepository<Activity, String> {

    List<Activity> findByProjectIdOrderByCreatedAtDesc(String projectId, Pageable page);
}
