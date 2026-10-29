package com.devflow.qa;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface TestCaseRepository extends JpaRepository<TestCase, String> {

    List<TestCase> findByProjectIdOrderByNumberAsc(String projectId);

    /** The highest case number in the project, or 0 (the next case is this plus one). */
    @Query("select coalesce(max(c.number), 0) from TestCase c where c.projectId = :projectId")
    int findMaxNumber(String projectId);

    /** Locks the case while a result is recorded, so two results can't both see the same "previous" run. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from TestCase c where c.id = :id")
    Optional<TestCase> findByIdForUpdate(String id);
}
