package com.devflow.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.devflow.common.ValidationException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TaskValidatorTest {

    private static final LocalDate EARLIEST = LocalDate.of(2026, 10, 26);
    private static final List<String> MEMBERS = List.of("u-1", "u-2");

    private static TaskValidator.Values values(String title, String type, String assigneeId, String dueDate,
            Integer storyPoints) {
        return new TaskValidator.Values(title, "", type, "todo", "high", assigneeId, dueDate, storyPoints);
    }

    private static Map<String, String> errors(TaskValidator.Values values, boolean isNew, String previousAssignee) {
        ValidationException ex = catchThrowableOfType(ValidationException.class,
                () -> TaskValidator.validate(values, isNew, EARLIEST, MEMBERS, previousAssignee).throwIfAny());
        return ex == null ? Map.of() : ex.errors();
    }

    @Test
    void acceptsAValidTask() {
        assertThat(errors(values("Fix login", "bug", "u-2", "2026-10-26", 3), true, null)).isEmpty();
    }

    @Test
    void usesTheFormsMessages() {
        Map<String, String> errors = errors(values("ab", null, "u-9", "2026-02-30", 4), true, null);
        assertThat(errors).containsEntry("title", "Use at least 3 characters.")
                .containsEntry("type", "Choose a type.")
                .containsEntry("assigneeId", "Choose someone on this project.")
                .containsEntry("dueDate", "Enter a valid date.")
                .containsEntry("storyPoints", "Choose a story point value.");
    }

    @Test
    void newTasksCantBeDueInThePastButExistingOnesCan() {
        assertThat(errors(values("Fix login", "bug", null, "2026-10-25", null), true, null))
                .containsEntry("dueDate", "The due date can’t be in the past.");
        assertThat(errors(values("Fix login", "bug", null, "2026-10-25", null), false, null)).isEmpty();
    }

    @Test
    void keepingAnAssigneeWhoLeftTheProjectIsAllowed() {
        assertThat(errors(values("Fix login", "bug", "u-9", null, null), false, "u-9")).isEmpty();
    }
}
