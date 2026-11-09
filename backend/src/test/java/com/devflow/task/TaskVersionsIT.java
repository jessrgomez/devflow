package com.devflow.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Task versions (Android groundwork): every saved change adds one, If-Match refuses a change made from
 * an outdated copy, and edits made at the same moment apply one after the other (none is lost).
 */
class TaskVersionsIT extends ApiIntegrationTest {

    private ResultActions patchIfMatch(String taskId, String ifMatch, String json) throws Exception {
        return mvc.perform(patch("/api/tasks/" + taskId).with(signedIn()).with(csrf()).header("If-Match", ifMatch)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private long version(String taskId) {
        Long version = jdbc.queryForObject("select version from tasks where id = ?", Long.class, taskId);
        return version == null ? -1 : version;
    }

    @Test
    void aTaskStartsAtVersionZeroAndEverySavedChangeAddsOne() throws Exception {
        getJson("/api/projects/p-web/tasks").andExpect(jsonPath("$[?(@.id == 't-142')].version").value(0));
        postJson("/api/projects/p-web/tasks", """
                {"title": "Offline sync", "description": "", "type": "task", "status": "todo",
                 "priority": "low", "assigneeId": null, "dueDate": null, "storyPoints": null}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.version").value(0));

        patchJson("/api/tasks/t-142", "{\"title\": \"Invoice history table\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1));
        patchJson("/api/tasks/t-142", "{\"status\": \"in_review\"}").andExpect(jsonPath("$.version").value(2));
        assertThat(version("t-142")).isEqualTo(2);
    }

    @Test
    void aChangeMadeFromAnOutdatedVersionIsRefusedWithTheLatestTask() throws Exception {
        patchIfMatch("t-142", "\"0\"", "{\"title\": \"Invoice history table\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1));

        // A second device still has version 0.
        patchIfMatch("t-142", "\"0\"", "{\"priority\": \"low\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("version_conflict"))
                .andExpect(jsonPath("$.detail").value("WEB-142 was changed by someone else after you opened it, so "
                        + "your changes weren’t saved. Check the latest version, then make your change again."))
                .andExpect(jsonPath("$.current.version").value(1))
                .andExpect(jsonPath("$.current.title").value("Invoice history table"))
                .andExpect(jsonPath("$.current.priority").value("high"));
        assertThat(jdbc.queryForObject("select priority from tasks where id = 't-142'", String.class)).isEqualTo("high");
        assertThat(version("t-142")).isEqualTo(1);

        // From the latest version (weak or plain forms too), the change goes through.
        patchIfMatch("t-142", "W/\"1\"", "{\"priority\": \"low\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.priority").value("low"))
                .andExpect(jsonPath("$.version").value(2));
        patchIfMatch("t-142", "2", "{\"priority\": \"medium\"}").andExpect(jsonPath("$.version").value(3));
        // "*" (and no If-Match at all, as the web app sends) means any version.
        patchIfMatch("t-142", "*", "{\"priority\": \"high\"}").andExpect(status().isOk());
        patchJson("/api/tasks/t-142", "{\"priority\": \"low\"}").andExpect(jsonPath("$.version").value(5));
    }

    @Test
    void anUnreadableIfMatchIsRefused() throws Exception {
        patchIfMatch("t-142", "\"abc\"", "{\"priority\": \"low\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_failed"))
                .andExpect(jsonPath("$.errors['If-Match']").exists());
        assertThat(version("t-142")).isZero();
    }

    @Test
    void someoneWhoCantEditTheTaskIsRefusedBeforeTheVersionIsCompared() throws Exception {
        actAs(VIEWER); // a member of Customer Portal with a read-only role
        patchIfMatch("t-142", "\"7\"", "{\"priority\": \"low\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("read_only"))
                .andExpect(jsonPath("$", not(hasKey("current"))));
    }

    @Test
    void editsMadeAtTheSameMomentAreAppliedOneAfterTheOther() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 5; round++) {
                String title = "Invoice history, round " + round;
                int points = List.of(1, 2, 3, 5, 8).get(round);
                CountDownLatch start = new CountDownLatch(1);
                List<Callable<Integer>> edits = List.of(
                        () -> edit(start, "{\"title\": \"" + title + "\"}"),
                        () -> edit(start, "{\"storyPoints\": " + points + "}"));
                List<Future<Integer>> results = new ArrayList<>();
                for (Callable<Integer> edit : edits) {
                    results.add(pool.submit(edit));
                }
                start.countDown();
                for (Future<Integer> result : results) {
                    assertThat(result.get(30, TimeUnit.SECONDS)).as("round %d", round).isEqualTo(200);
                }
                // Neither edit wrote back an outdated copy of the other's field.
                assertThat(jdbc.queryForObject("select title from tasks where id = 't-142'", String.class)).isEqualTo(title);
                assertThat(jdbc.queryForObject("select story_points from tasks where id = 't-142'", Integer.class))
                        .isEqualTo(points);
            }
            assertThat(version("t-142")).isEqualTo(10);
        } finally {
            pool.shutdownNow();
        }
    }

    private int edit(CountDownLatch start, String json) throws Exception {
        start.await();
        return mvc.perform(patch("/api/tasks/t-142").with(signedIn()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andReturn().getResponse().getStatus();
    }
}
