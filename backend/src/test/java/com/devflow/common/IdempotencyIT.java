package com.devflow.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Idempotency-Key (Android groundwork): a change sent again with the same key is applied once. */
class IdempotencyIT extends ApiIntegrationTest {

    private static final String TASKS = "/api/projects/p-web/tasks";
    private static final String KEY = "6f1c2e0a-8a51-4d0e-9a57-0b6a3a0d7e11";

    /** The real store; a test can make one of its steps fail. */
    @MockitoSpyBean
    private IdempotencyStore store;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private PlatformTransactionManager transactionManager;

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
    void theSameKeyWithAnotherIfMatchIsRefused() throws Exception {
        String json = "{\"priority\": \"low\"}";
        patchWithKey("\"0\"", json).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        patchWithKey("\"0\"", json)
                .andExpect(status().isOk())
                .andExpect(header().string(IdempotencyFilter.REPLAYED_HEADER, "true"));
        patchWithKey("\"1\"", json)
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("idempotency_key_reused"));
        patchWithKey(null, json).andExpect(status().is(422));
        assertThat(count("select version from tasks where id = 't-142'")).isEqualTo(1);
    }

    private ResultActions patchWithKey(String ifMatch, String json) throws Exception {
        var request = patch("/api/tasks/t-142").with(signedIn()).with(csrf()).header(IdempotencyFilter.HEADER, KEY)
                .contentType(MediaType.APPLICATION_JSON).content(json);
        if (ifMatch != null) {
            request.header("If-Match", ifMatch);
        }
        return mvc.perform(request);
    }

    @Test
    void theChangeAndItsKeptAnswerAreSavedTogether() throws Exception {
        // The answer can't be kept (say the connection drops): the task isn't kept either.
        doThrow(new DataAccessResourceFailureException("Connection lost")).when(store)
                .finish(any(), any(), anyInt(), any(), any());
        postWithKey(TASKS, KEY, task("Offline sync"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("server_error"));
        assertThat(tasksTitled("Offline sync")).isZero();
        assertThat(count("select count(*) from activity where target = 'WEB-153'")).isZero();
        assertThat(count("select count(*) from notifications where target = 'WEB-153'")).isZero();
        assertThat(count("select count(*) from idempotency_keys")).isZero();

        // So the device's retry runs it, once.
        reset(store);
        postWithKey(TASKS, KEY, task("Offline sync"))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist(IdempotencyFilter.REPLAYED_HEADER))
                .andExpect(jsonPath("$.key").value("WEB-153"));
        postWithKey(TASKS, KEY, task("Offline sync"))
                .andExpect(header().string(IdempotencyFilter.REPLAYED_HEADER, "true"));
        assertThat(tasksTitled("Offline sync")).isEqualTo(1);
        assertThat(count("select count(*) from activity where target = 'WEB-153'")).isEqualTo(1);
    }

    @Test
    void aRetrySentWhileTheFirstRequestRunsGetsItsAnswer() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<MockHttpServletResponse>> sent = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                Callable<MockHttpServletResponse> send = () -> {
                    start.await();
                    return postWithKey(TASKS, KEY, task("Offline sync")).andReturn().getResponse();
                };
                sent.add(pool.submit(send));
            }
            start.countDown();
            List<String> bodies = new ArrayList<>();
            int replayed = 0;
            for (Future<MockHttpServletResponse> future : sent) {
                MockHttpServletResponse response = future.get(60, TimeUnit.SECONDS);
                assertThat(response.getStatus()).isEqualTo(201);
                bodies.add(response.getContentAsString(StandardCharsets.UTF_8));
                if ("true".equals(response.getHeader(IdempotencyFilter.REPLAYED_HEADER))) {
                    replayed++;
                }
            }
            assertThat(replayed).isEqualTo(2);
            assertThat(bodies).containsOnly(bodies.get(0));
            assertThat(tasksTitled("Offline sync")).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aRetryThatWaitedTooLongForTheFirstRequestIsAskedToTryAgain() throws Exception {
        doThrow(new CannotAcquireLockException("Lock wait timeout exceeded")).when(store)
                .start(any(), any(), any(), any());
        postWithKey(TASKS, KEY, task("Offline sync"))
                .andExpect(status().isConflict())
                .andExpect(header().string("Retry-After", "2"))
                .andExpect(jsonPath("$.code").value("idempotency_in_progress"));
        assertThat(tasksTitled("Offline sync")).isZero();
    }

    @Test
    void aRetryWaitsForTheFirstRequestOnlyAFewSeconds() throws Exception {
        // Another request holds the key: its row is written but not committed.
        try (Connection first = dataSource.getConnection()) {
            first.setAutoCommit(false);
            try (PreparedStatement insert = first.prepareStatement("insert into idempotency_keys (user_id,"
                    + " idempotency_key, request_hash, state, created_at) values (?, ?, 'x', 'in_progress', ?)")) {
                insert.setString(1, MEMBER);
                insert.setString(2, KEY);
                insert.setTimestamp(3, Timestamp.from(Instant.now()));
                insert.executeUpdate();
            }
            long started = System.nanoTime();
            postWithKey(TASKS, KEY, task("Offline sync"))
                    .andExpect(status().isConflict())
                    .andExpect(header().string("Retry-After", "2"))
                    .andExpect(jsonPath("$.code").value("idempotency_in_progress"));
            assertThat(Duration.ofNanos(System.nanoTime() - started))
                    .isGreaterThanOrEqualTo(Duration.ofSeconds(IdempotencyStore.CLAIM_LOCK_WAIT_SECONDS - 1))
                    .isLessThan(Duration.ofSeconds(20));
            first.rollback(); // that request failed
        }
        postWithKey(TASKS, KEY, task("Offline sync")).andExpect(status().isCreated());
        assertThat(tasksTitled("Offline sync")).isEqualTo(1);
    }

    @Test
    void theShortLockWaitIsOnlyForTheClaim() {
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            Integer before = jdbc.queryForObject("select @@session.innodb_lock_wait_timeout", Integer.class);
            Integer during = store.withShortLockWait(
                    () -> jdbc.queryForObject("select @@session.innodb_lock_wait_timeout", Integer.class));
            assertThat(during).isEqualTo(IdempotencyStore.CLAIM_LOCK_WAIT_SECONDS);
            // The same connection, back in the pool afterwards, has its own value again.
            assertThat(jdbc.queryForObject("select @@session.innodb_lock_wait_timeout", Integer.class))
                    .isEqualTo(before);
        });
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
