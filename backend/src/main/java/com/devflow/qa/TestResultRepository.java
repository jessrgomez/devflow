package com.devflow.qa;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface TestResultRepository extends JpaRepository<TestResult, String> {

    /** The parts of a result the QA summary needs. */
    record ResultState(String testCaseId, String status, Instant executedAt) {
    }

    List<TestResult> findByProjectIdOrderByExecutedAtAsc(String projectId);

    List<TestResult> findByBugTaskIdOrderByExecutedAtAsc(String bugTaskId);

    /** The case's newest result. Results of one case never share an executedAt (see TestResultService). */
    Optional<TestResult> findFirstByTestCaseIdOrderByExecutedAtDesc(String testCaseId);

    @Query("select new com.devflow.qa.TestResultRepository$ResultState(r.testCaseId, r.status, r.executedAt)"
            + " from TestResult r where r.projectId = :projectId")
    List<ResultState> findStatesByProjectId(String projectId);
}
