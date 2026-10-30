package com.devflow.bug;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface BugEventRepository extends JpaRepository<BugEvent, String> {

    /** Oldest first (BugService never gives two events of a bug the same time). */
    List<BugEvent> findByTaskIdOrderByCreatedAtAscIdAsc(String taskId);

    Optional<BugEvent> findFirstByTaskIdOrderByCreatedAtDesc(String taskId);
}
