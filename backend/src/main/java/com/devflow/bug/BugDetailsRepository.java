package com.devflow.bug;

import com.devflow.task.Task;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface BugDetailsRepository extends JpaRepository<BugDetails, String> {

    /** The bug (a task of type bug) with this key, e.g. WEB-145. */
    @Query("select t from Task t where t.key = :key and t.type = 'bug'")
    Optional<Task> findBugTask(String key);

    /** Locks the bug while it moves along the workflow, so two people can't move it from the same status. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from BugDetails b where b.taskId = :taskId")
    Optional<BugDetails> findByIdForUpdate(String taskId);
}
