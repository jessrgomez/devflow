package com.devflow.task;

import java.util.List;
import java.util.Map;

/** Task keys and labels from src/constants/taskMeta.js. The API sends and receives the keys. */
public final class TaskMeta {

    public static final String TODO = "todo";
    public static final String DONE = "done";
    public static final String BUG = "bug";

    public static final List<String> TYPES = List.of("story", "task", BUG);

    /** In workflow order. The labels are used in activity entries ("moved WEB-142 to In QA"). */
    public static final Map<String, String> STATUS_LABELS = Map.of(
            TODO, "To do",
            "in_progress", "In progress",
            "in_review", "In review",
            "qa", "In QA",
            DONE, "Done");

    public static final List<String> PRIORITIES = List.of("critical", "high", "medium", "low");

    public static final List<Integer> STORY_POINTS = List.of(1, 2, 3, 5, 8, 13);

    private TaskMeta() {
    }
}
