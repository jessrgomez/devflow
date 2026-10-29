package com.devflow.qa;

import java.util.List;
import java.util.Map;

/** Result keys and labels from src/constants/qaMeta.js. */
final class QaMeta {

    static final String PASSED = "passed";
    static final String FAILED = "failed";
    static final String BLOCKED = "blocked";

    /** Results a tester can record. The labels are used in activity entries ("marked TC-311 as failed"). */
    static final Map<String, String> RESULT_LABELS = Map.of(PASSED, "Passed", FAILED, "Failed", BLOCKED, "Blocked");

    /** Task statuses that mean "the fix is ready for QA" for a bug linked to a failed test. */
    static final List<String> FIX_READY_STATUSES = List.of("qa", "done");

    private QaMeta() {
    }
}
