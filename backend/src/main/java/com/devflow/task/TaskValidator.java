package com.devflow.task;

import com.devflow.common.FieldErrors;
import com.devflow.common.Text;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.regex.Pattern;

/** The task form rules from src/utils/taskValidation.js, with the same messages. */
public final class TaskValidator {

    public static final int TITLE_MIN = 3;
    public static final int TITLE_MAX = 120;
    public static final int DESCRIPTION_MAX = 2000;
    private static final Pattern DATE_PATTERN = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");

    /** Trimmed values. dueDate is "YYYY-MM-DD" or null. */
    public record Values(String title, String description, String type, String status, String priority,
            String assigneeId, String dueDate, Integer storyPoints) {

        static Values of(TaskRequest request) {
            return new Values(Text.trim(request.title()), Text.trim(request.description()), request.type(),
                    request.status(), request.priority(), Text.trimToNull(request.assigneeId()),
                    Text.trimToNull(request.dueDate()), request.storyPoints());
        }

        static Values of(Task task) {
            return new Values(task.getTitle(), task.getDescription(), task.getType(), task.getStatus(),
                    task.getPriority(), task.getAssigneeId(),
                    task.getDueDate() == null ? null : task.getDueDate().toString(), task.getStoryPoints());
        }
    }

    /**
     * @param isNew               new tasks can't be due before {@code earliestDueDate}
     * @param memberIds           the project's members (who a task can be assigned to)
     * @param previousAssigneeId  the assignee before this edit: keeping someone who has left
     *                            the project is allowed, so a status change doesn't fail
     */
    static FieldErrors validate(Values values, boolean isNew, LocalDate earliestDueDate, List<String> memberIds,
            String previousAssigneeId) {
        FieldErrors errors = new FieldErrors();
        String title = values.title();

        if (title.isEmpty()) {
            errors.add("title", "Enter a title.");
        } else if (title.length() < TITLE_MIN) {
            errors.add("title", "Use at least " + TITLE_MIN + " characters.");
        } else if (title.length() > TITLE_MAX) {
            errors.add("title", "Keep the title under " + TITLE_MAX + " characters (now " + title.length() + ").");
        }

        if (values.type() == null || !TaskMeta.TYPES.contains(values.type())) {
            errors.add("type", "Choose a type.");
        }
        if (values.status() == null || !TaskMeta.STATUS_LABELS.containsKey(values.status())) {
            errors.add("status", "Choose a status.");
        }
        if (values.priority() == null || !TaskMeta.PRIORITIES.contains(values.priority())) {
            errors.add("priority", "Choose a priority.");
        }

        String assigneeId = values.assigneeId();
        if (assigneeId != null && !assigneeId.equals(previousAssigneeId) && !memberIds.contains(assigneeId)) {
            errors.add("assigneeId", "Choose someone on this project.");
        }

        if (values.dueDate() != null) {
            LocalDate dueDate = parseDate(values.dueDate());
            if (dueDate == null) {
                errors.add("dueDate", "Enter a valid date.");
            } else if (isNew && dueDate.isBefore(earliestDueDate)) {
                errors.add("dueDate", "The due date can’t be in the past.");
            }
        }

        if (values.description().length() > DESCRIPTION_MAX) {
            errors.add("description", "Keep the description under " + DESCRIPTION_MAX + " characters (now "
                    + values.description().length() + ").");
        }

        if (values.storyPoints() != null && !TaskMeta.STORY_POINTS.contains(values.storyPoints())) {
            errors.add("storyPoints", "Choose a story point value.");
        }

        return errors;
    }

    /** "2026-10-31" -> the date; null for anything else, including impossible dates like 2026-02-30. */
    static LocalDate parseDate(String text) {
        if (!DATE_PATTERN.matcher(text).matches()) {
            return null;
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    private TaskValidator() {
    }
}
