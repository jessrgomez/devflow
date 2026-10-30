package com.devflow.qa;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface TestCaseRepository extends JpaRepository<TestCase, String> {

    List<TestCase> findByProjectIdOrderByNumberAsc(String projectId);

    /** The highest case number in the project, or 0 (the next case is this plus one). */
    @Query("select coalesce(max(c.number), 0) from TestCase c where c.projectId = :projectId")
    int findMaxNumber(String projectId);

    /** Locks the case while a result is recorded, so two results can't both see the same "previous" run. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from TestCase c where c.id = :id")
    Optional<TestCase> findByIdForUpdate(String id);

    /** Global search: test cases by key, title, suite, or the key of the task they test. */
    @Query("""
            select c from TestCase c
            where (lower(c.key) like :pattern escape '!' or lower(c.title) like :pattern escape '!'
              or lower(c.suite) like :pattern escape '!'
              or c.taskId in (select t.id from Task t where lower(t.key) like :pattern escape '!'))
              and c.projectId in :projectIds
            order by case when lower(c.key) = :exact then 0
                          when lower(c.key) like :prefix escape '!' then 1
                          when lower(c.title) like :pattern escape '!' then 2
                          else 3 end, c.updatedAt desc""")
    List<TestCase> search(String pattern, String prefix, String exact, Collection<String> projectIds, Limit limit);
}
