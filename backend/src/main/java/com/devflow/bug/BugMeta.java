package com.devflow.bug;

import com.devflow.task.TaskMeta;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Bug keys and labels from src/constants/bugMeta.js. The API sends and receives the keys. */
public final class BugMeta {

    public static final String OPEN = "open";
    public static final String TRIAGED = "triaged";
    public static final String IN_PROGRESS = "in_progress";
    public static final String READY_FOR_QA = "ready_for_qa";
    public static final String QA_TESTING = "qa_testing";
    public static final String VERIFIED = "verified";
    public static final String CLOSED = "closed";

    /** In workflow order. */
    public static final Map<String, String> STATUS_LABELS = ordered(
            OPEN, "Open",
            TRIAGED, "Triaged",
            IN_PROGRESS, "In progress",
            READY_FOR_QA, "Ready for QA",
            QA_TESTING, "QA testing",
            VERIFIED, "Verified",
            CLOSED, "Closed");

    /**
     * The board column (tasks.status) of each workflow status, so a bug sits in the
     * right column on the project board and in My Tasks.
     */
    public static final Map<String, String> BOARD_STATUS = Map.of(
            OPEN, TaskMeta.TODO,
            TRIAGED, TaskMeta.TODO,
            IN_PROGRESS, "in_progress",
            READY_FOR_QA, "qa",
            QA_TESTING, "qa",
            VERIFIED, TaskMeta.DONE,
            CLOSED, TaskMeta.DONE);

    /** The summary cards: Open, In progress (being fixed or tested) and Resolved. */
    public static final List<String> OPEN_GROUP = List.of(OPEN, TRIAGED);
    public static final List<String> IN_PROGRESS_GROUP = List.of(IN_PROGRESS, READY_FOR_QA, QA_TESTING);
    public static final List<String> RESOLVED_GROUP = List.of(VERIFIED, CLOSED);

    /** Most severe first (the "severity" sort uses this order). */
    public static final List<String> SEVERITIES = List.of("critical", "major", "minor", "trivial");

    public static final List<String> ENVIRONMENTS = List.of("production", "staging", "development", "local");

    /** A bug's starting severity when only its priority is known (QA handoff, task form). */
    public static final Map<String, String> SEVERITY_FOR_PRIORITY = Map.of(
            "critical", "critical",
            "high", "major",
            "medium", "minor",
            "low", "trivial");

    /** Edits and new attachments stop once a bug is closed: reopen it first. */
    public static boolean isLocked(String status) {
        return CLOSED.equals(status);
    }

    private static Map<String, String> ordered(String... keysAndLabels) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndLabels.length; i += 2) {
            map.put(keysAndLabels[i], keysAndLabels[i + 1]);
        }
        return Collections.unmodifiableMap(map);
    }

    private BugMeta() {
    }
}
