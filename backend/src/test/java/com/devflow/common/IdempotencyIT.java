package com.devflow.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** Idempotency-Key (Android groundwork): a change sent again with the same key is applied once. */
class IdempotencyIT extends ApiIntegrationTest {

    private static final String TASKS = "/api/projects/p-web/tasks";
    private static final String KEY = "6f1c2e0a-8a51-4d0e-9a57-0b6a3a0d7e11";

    @Autowired
    private IdempotencyStore store;

    private static String task(String title) {
        return """
                {"title": "%s", "description": "", "type": "task", "status": "todo",
                 "priority": "low", "assigneeId": null, "dueDate": null, "storyPoints": null}""".formatted(title);
    }

    private ResultActions postWithKey(String url, String key, String json) throws Exception {
        return mvc.perform(post(url).with(signedIn()).with(csrf()).header(IdempotencyFilter.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private int tasksTitled(String title) {
        return count("select count(*) from tasks where title = ?", title);
    }

    @Test
    void aCreateSentAgainWithTheSameKeyIsAppliedOnceAndGetsTheSameAnswer() throws Exception {
        String first = postWithKey(TASKS, KEY, task("Offline sync"))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist(IdempotencyFilter.REPLAYED_HEADER))
                .andExpect(jsonPath("$.key").value("WEB-153"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        String again = postWithKey(TASKS, KEY, task("Offline sync"))
                .andExpect(status().isCreated())
                .andExpect(header().string(IdempotencyFilter.REPLAYED_HEADER, "true"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(again).isEqualTo(first);
        assertThat(tasksTitled("Offline sync")).isEqualTo(1);
        assertThat(count("select count(*) from activity where target = 'WEB-153'")).isEqualTo(1);
        // Without a key, every request runs, as before.
        postJson(TASKS, task("Offline sync")).andExpect(jsonPath("$.key").value("WEB-154"));
    }

    @Test
    void aChangeSentAgainIsAppliedOnce() throws Exception {
        String json = "{\"status\": \"in_review\"}";
        mvc.perform(patch("/api/tasks/t-142").with(signedIn()).with(csrf()).header(IdempotencyFilter.HEADER, KEY)
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1));
        mvc.perform(patch("/api/tasks/t-142").with(signedIn()).with(csrf()).header(IdempotencyFilter.HEADER, KEY)
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk())
                .andExpect(header().string(IdempotencyFilter.REPLAYED_HEADER, "true"))
                .andExpect(jsonPath("$.version").value(1));
        assertThat(count("select version from tasks where id = 't-142'")).isEqualTo(1);
        assertThat(count("select count(*) from activity where target = 'WEB-142' and detail = 'to In review'"))
                .isEqualTo(1);
    }

    @Test
    void theSameKeyWithAnotherRequestIsRefused() throws Exception {
        postWithKey(TASKS, KEY, task("Offline sync")).andExpect(status().isCreated());
        postWithKey(TASKS, KEY, task("Something else"))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("idempotency_key_reused"));
        postWithKey("/api/projects/p-pay/tasks", KEY, task("Offline sync"))
                .andExpect(status().is(422));
        assertThat(tasksTitled("Something else")).isZero();
        assertThat(count("select count(*) from tasks where title = 'Offline sync' and project_id = 'p-pay'")).isZero();
    }

    @Test
    void anErrorIsNotKeptSoTheRetryRunsAgain() throws Exception {
        postWithKey(TASKS, KEY, task("ab"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_failed"));
        assertThat(count("select count(*) from idempotency_keys")).isZero();

        // The device fixes the change and sends it with the same key.
        postWithKey(TASKS, KEY, task("Offline sync"))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist(IdempotencyFilter.REPLAYED_HEADER));
        assertThat(tasksTitled("Offline sync")).isEqualTo(1);
    }

    @Test
    void keysBelongToWhoeverSentThem() throws Exception {
        postWithKey(TASKS, KEY, task("Offline sync")).andExpect(status().isCreated());
        actAs(MANAGER);
        postWithKey(TASKS, KEY, task("Offline sync"))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist(IdempotencyFilter.REPLAYED_HEADER))
                .andExpect(jsonPath("$.reporterId").value(MANAGER));
        assertThat(tasksTitled("Offline sync")).isEqualTo(2);
    }

    @Test
    void anUnusableKeyIsRefused() throws Exception {
        postWithKey(TASKS, "two words", task("Offline sync"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_idempotency_key"));
        postWithKey(TASKS, "k".repeat(256), task("Offline sync")).andExpect(status().isBadRequest());
        assertThat(tasksTitled("Offline sync")).isZero();
    }

    @Test
    void aRetryWhileTheFirstRequestRunsWaitsUnlessThatRequestWasCutOff() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        jdbc.update("insert into idempotency_keys (user_id, idempotency_key, request_hash, state, created_at)"
                + " values (?, ?, ?, 'in_progress', ?)", MEMBER, KEY, hash("POST", TASKS, task("Offline sync")),
                Timestamp.from(now));

        postWithKey(TASKS, KEY, task("Offline sync"))
                .andExpect(status().isConflict())
                .andExpect(header().string("Retry-After", "2"))
                .andExpect(jsonPath("$.code").value("idempotency_in_progress"));
        assertThat(tasksTitled("Offline sync")).isZero();

        // Still "in progress" after 10 minutes: the server stopped before answering, so the retry runs.
        jdbc.update("update idempotency_keys set created_at = ?", Timestamp.from(now.minus(Duration.ofMinutes(11))));
        postWithKey(TASKS, KEY, task("Offline sync")).andExpect(status().isCreated());
        assertThat(tasksTitled("Offline sync")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select state from idempotency_keys", String.class)).isEqualTo("done");
    }

    @Test
    void answersAreKeptForThirtyDays() throws Exception {
        postWithKey(TASKS, KEY, task("Offline sync")).andExpect(status().isCreated());
        postWithKey(TASKS, "another-key", task("Second")).andExpect(status().isCreated());
        jdbc.update("update idempotency_keys set created_at = ? where idempotency_key = ?",
                Timestamp.from(Instant.now().minus(Duration.ofDays(31))), KEY);

        store.deleteExpired();

        assertThat(jdbc.queryForList("select idempotency_key from idempotency_keys", String.class))
                .containsExactly("another-key");
    }

    @Test
    void signedOutRequestsAreLeftAlone() throws Exception {
        actAs(null);
        postWithKey(TASKS, KEY, task("Offline sync"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
        assertThat(count("select count(*) from idempotency_keys")).isZero();
    }

    /** As IdempotencyFilter computes it. */
    private static String hash(String method, String path, String body) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update((method + " " + path + "\n").getBytes(StandardCharsets.UTF_8));
        digest.update(body.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(digest.digest());
    }
}
