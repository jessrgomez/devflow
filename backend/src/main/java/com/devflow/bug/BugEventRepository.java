package com.devflow.bug;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;

interface BugEventRepository extends JpaRepository<BugEvent, String> {

    /** Oldest first (BugService never gives two events of a bug the same time). */
    List<BugEvent> findByTaskIdOrderByCreatedAtAscIdAsc(String taskId);

    Optional<BugEvent> findFirstByTaskIdOrderByCreatedAtDesc(String taskId);

    /** Who started work on the bug (triaged -> in progress) or sent a fix to QA: they can't test its fixes. */
    @Query("""
            select distinct e.actorId from BugEvent e
            where e.taskId = :taskId and e.type = 'transition' and e.actorId is not null
              and (e.toStatus = 'ready_for_qa' or (e.fromStatus = 'triaged' and e.toStatus = 'in_progress'))""")
    Set<String> findFixerIds(String taskId);
}
