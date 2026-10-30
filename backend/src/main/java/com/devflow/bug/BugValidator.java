package com.devflow.bug;

import com.devflow.common.FieldErrors;
import com.devflow.common.Text;
import com.devflow.task.TaskMeta;
import com.devflow.task.TaskValidator;
import java.util.List;

/** The bug form rules from src/utils/bugValidation.js, with the same messages. */
final class BugValidator {

    static final int STEPS_MAX = 4000;
    static final int RESULT_MAX = 1000;
    static final int BROWSER_MAX = 120;

    /** Trimmed values; environment, assigneeId and relatedTaskId are null when not set. */
    record Values(String title, String description, String stepsToReproduce, String expectedResult,
            String actualResult, String severity, String priority, String environment, String browserDevice,
            String assigneeId, String relatedTaskId) {

        static Values of(BugRequest request) {
            return new Values(Text.trim(request.title()), Text.trim(request.description()),
                    Text.trim(request.stepsToReproduce()), Text.trim(request.expectedResult()),
                    Text.trim(request.actualResult()), request.severity(), request.priority(),
                    Text.trimToNull(request.environment()), Text.trim(request.browserDevice()),
                    Text.trimToNull(request.assigneeId()), Text.trimToNull(request.relatedTaskId()));
        }
    }

    private BugValidator() {
    }

    /**
     * @param current            the bug before this edit, or null for a new bug. Bugs from before
     *                           bug tracking may have no steps or results yet: those can stay empty
     *                           when edited, but text that is there can't be removed.
     * @param memberIds          the project's members (who a bug can be assigned to)
     * @param previousAssigneeId keeping someone who has left the project is allowed
     */
    static FieldErrors validate(Values values, BugDetails current, List<String> memberIds,
            String previousAssigneeId) {
        FieldErrors errors = new FieldErrors();

        String title = values.title();
        if (title.isEmpty()) {
            errors.add("title", "Enter a title.");
        } else if (title.length() < TaskValidator.TITLE_MIN) {
            errors.add("title", "Use at least " + TaskValidator.TITLE_MIN + " characters.");
        } else if (title.length() > TaskValidator.TITLE_MAX) {
            errors.add("title", "Keep the title under " + TaskValidator.TITLE_MAX + " characters (now "
                    + title.length() + ").");
        }
        if (values.description().length() > TaskValidator.DESCRIPTION_MAX) {
            errors.add("description", "Keep the description under " + TaskValidator.DESCRIPTION_MAX
                    + " characters (now " + values.description().length() + ").");
        }

        checkText(errors, "stepsToReproduce", values.stepsToReproduce(), STEPS_MAX,
                "List the steps that make the bug happen.", current == null ? null : current.getStepsToReproduce());
        checkText(errors, "expectedResult", values.expectedResult(), RESULT_MAX,
                "Describe what should happen.", current == null ? null : current.getExpectedResult());
        checkText(errors, "actualResult", values.actualResult(), RESULT_MAX,
                "Describe what happens instead.", current == null ? null : current.getActualResult());

        if (values.severity() == null || !BugMeta.SEVERITIES.contains(values.severity())) {
            errors.add("severity", "Choose a severity.");
        }
        if (values.priority() == null || !TaskMeta.PRIORITIES.contains(values.priority())) {
            errors.add("priority", "Choose a priority.");
        }
        if (values.environment() != null && !BugMeta.ENVIRONMENTS.contains(values.environment())) {
            errors.add("environment", "Choose an environment.");
        }
        if (values.browserDevice().length() > BROWSER_MAX) {
            errors.add("browserDevice", "Keep this under " + BROWSER_MAX + " characters (now "
                    + values.browserDevice().length() + ").");
        }

        String assigneeId = values.assigneeId();
        if (assigneeId != null && !assigneeId.equals(previousAssigneeId) && !memberIds.contains(assigneeId)) {
            errors.add("assigneeId", "Choose someone on this project.");
        }
        return errors;
    }

    /** Required for new bugs (before is null); on an edit, required unless it was already empty. */
    private static void checkText(FieldErrors errors, String field, String value, int max, String missingMessage,
            String before) {
        if (value.isEmpty() && (before == null || !before.isEmpty())) {
            errors.add(field, missingMessage);
        } else if (value.length() > max) {
            errors.add(field, "Keep this under " + max + " characters (now " + value.length() + ").");
        }
    }
}
