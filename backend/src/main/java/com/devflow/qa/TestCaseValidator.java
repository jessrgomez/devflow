package com.devflow.qa;

import com.devflow.common.FieldErrors;
import com.devflow.task.TaskMeta;
import java.util.List;

/**
 * The test case form rules from src/utils/testCaseValidation.js, with the same
 * messages. Step errors use keys like "steps.0.action".
 */
final class TestCaseValidator {

    static final int TITLE_MIN = 3;
    static final int TITLE_MAX = 120;
    static final int SUITE_MAX = 40;
    static final int PRECONDITIONS_MAX = 1000;
    static final int STEP_TEXT_MAX = 500;
    static final int STEPS_MAX = 20;

    /** Trimmed values. */
    record Values(String title, String suite, String priority, String taskId, String preconditions,
            List<TestStep> steps) {
    }

    /** @param allowedTaskIds the tasks in the test case's project */
    static FieldErrors validate(Values values, List<String> allowedTaskIds) {
        FieldErrors errors = new FieldErrors();
        String title = values.title();
        String suite = values.suite();

        if (title.isEmpty()) {
            errors.add("title", "Enter a title.");
        } else if (title.length() < TITLE_MIN) {
            errors.add("title", "Use at least " + TITLE_MIN + " characters.");
        } else if (title.length() > TITLE_MAX) {
            errors.add("title", "Keep the title under " + TITLE_MAX + " characters (now " + title.length() + ").");
        }

        if (suite.isEmpty()) {
            errors.add("suite", "Enter a suite, for example “Checkout”.");
        } else if (suite.length() > SUITE_MAX) {
            errors.add("suite", "Keep the suite name under " + SUITE_MAX + " characters.");
        }

        if (values.priority() == null || !TaskMeta.PRIORITIES.contains(values.priority())) {
            errors.add("priority", "Choose a priority.");
        }

        if (values.taskId() != null && !allowedTaskIds.contains(values.taskId())) {
            errors.add("taskId", "Choose a task in this project.");
        }

        if (values.preconditions().length() > PRECONDITIONS_MAX) {
            errors.add("preconditions", "Keep the preconditions under " + PRECONDITIONS_MAX + " characters (now "
                    + values.preconditions().length() + ").");
        }

        List<TestStep> steps = values.steps();
        if (steps.isEmpty()) {
            errors.add("steps", "Add at least one step.");
        } else if (steps.size() > STEPS_MAX) {
            errors.add("steps", "A test case can have up to " + STEPS_MAX + " steps.");
        }
        for (int i = 0; i < steps.size(); i++) {
            checkStepText(errors, "steps." + i + ".action", steps.get(i).action(), "Describe what to do.");
            checkStepText(errors, "steps." + i + ".expected", steps.get(i).expected(), "Describe the expected result.");
        }
        return errors;
    }

    private static void checkStepText(FieldErrors errors, String field, String text, String emptyMessage) {
        if (text.isEmpty()) {
            errors.add(field, emptyMessage);
        } else if (text.length() > STEP_TEXT_MAX) {
            errors.add(field, "Keep this under " + STEP_TEXT_MAX + " characters (now " + text.length() + ").");
        }
    }

    private TestCaseValidator() {
    }
}
