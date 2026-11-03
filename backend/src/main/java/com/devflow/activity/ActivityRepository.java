package com.devflow.activity;

import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ActivityRepository extends JpaRepository<Activity, String> {

    List<Activity> findByProjectIdOrderByCreatedAtDesc(String projectId, Pageable page);

    /** A task's status moves ("status_change", and "completed" for Done), oldest first. */
    @org.springframework.data.jpa.repository.Query("""
            select a from Activity a
            where a.projectId = :projectId and a.target = :taskKey and a.type in ('status_change', 'completed')
            order by a.createdAt asc, a.id asc""")
    List<Activity> findStatusMoves(String projectId, String taskKey);
}
