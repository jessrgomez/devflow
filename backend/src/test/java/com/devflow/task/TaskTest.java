package com.devflow.task;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** Every saved change of a task gets a later updatedAt, so Hibernate always writes it and adds a version. */
class TaskTest {

    private static final Instant T = Instant.parse("2026-11-19T12:00:00Z");

    private static TaskValidator.Values values(String title) {
        return new TaskValidator.Values(title, "", "task", "todo", "low", null, null, null);
    }

    @Test
    void aNewTaskIsUpdatedWhenItIsCreated() {
        Task task = new Task("t-1", "p-web", 1, "WEB-1", "u-1", T);
        task.apply(values("Offline sync"), T);
        assertThat(task.getUpdatedAt()).isEqualTo(T);
    }

    @Test
    void changesInTheSameMillisecondStillMoveUpdatedAtOn() {
        Task task = new Task("t-1", "p-web", 1, "WEB-1", "u-1", T);
        task.apply(values("Offline sync"), T);
        ReflectionTestUtils.setField(task, "version", 0L); // saved

        task.touch(T); // files attached in the same millisecond
        assertThat(task.getUpdatedAt()).isEqualTo(T.plusMillis(1));
        task.apply(values("Offline sync"), T); // a bug step that leaves every field as it was
        assertThat(task.getUpdatedAt()).isEqualTo(T.plusMillis(2));
        task.setReleaseId("rel-1", T.plusMillis(10));
        assertThat(task.getUpdatedAt()).isEqualTo(T.plusMillis(10));
        task.touch(T.plusMillis(5)); // a clock behind the last change
        assertThat(task.getUpdatedAt()).isEqualTo(T.plusMillis(11));
    }
}
