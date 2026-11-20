package com.devflow.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.Part;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.SmartTransactionObject;

/**
 * IdempotencyFilter's transaction, without a database (IdempotencyIT checks it on MySQL): the change
 * and its kept answer commit together, and anything that isn't kept is rolled back without a success
 * reaching the client.
 */
class IdempotencyFilterTest {

    private static final String KEY = "6f1c2e0a-8a51-4d0e-9a57-0b6a3a0d7e11";
    private static final String BODY = "{\"title\": \"Offline sync\"}";
    private static final String CREATED = "{\"key\":\"WEB-153\"}";

    private final List<String> events = new ArrayList<>();
    private final Transactions transactions = new Transactions();
    private final IdempotencyStore store = mock(IdempotencyStore.class);
    private IdempotencyFilter filter;

    @BeforeEach
    void setUp() {
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.isSignedIn()).thenReturn(true);
        when(currentUser.id()).thenReturn("u-1");
        TimeSource time = new TimeSource(Clock.fixed(Instant.parse("2026-11-19T12:00:00Z"), ZoneOffset.UTC));
        filter = new IdempotencyFilter(store, currentUser, time, transactions);
        when(store.withShortLockWait(any())).thenAnswer(call -> {
            events.add("short lock wait");
            return ((Supplier<?>) call.getArgument(0)).get();
        });
        when(store.start(any(), any(), any(), any())).thenReturn(true);
        doAnswer(call -> events.add("finish")).when(store).finish(any(), any(), anyInt(), any(), any());
    }

    private static MockHttpServletRequest post(String ifMatch) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/projects/p-web/tasks");
        request.setContentType("application/json");
        request.setContent(BODY.getBytes(StandardCharsets.UTF_8));
        request.addHeader(IdempotencyFilter.HEADER, KEY);
        if (ifMatch != null) {
            request.addHeader("If-Match", ifMatch);
        }
        return request;
    }

    /** The controller: reads the body again and answers with this status. */
    private FilterChain answering(int status, String body) {
        return (request, response) -> {
            assertThat(new String(request.getInputStream().readAllBytes(), StandardCharsets.UTF_8)).isEqualTo(BODY);
            events.add("request");
            HttpServletResponse http = (HttpServletResponse) response;
            http.setStatus(status);
            http.setContentType("application/json");
            http.getWriter().write(body);
        };
    }

    private MockHttpServletResponse send(MockHttpServletRequest request, FilterChain chain) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }

    @Test
    void requestsWithoutAKeyGetNoTransaction() throws Exception {
        MockHttpServletRequest request = post(null);
        request.removeHeader(IdempotencyFilter.HEADER);
        MockHttpServletResponse response = send(request, answering(201, CREATED));
        assertThat(response.getContentAsString()).isEqualTo(CREATED);
        assertThat(events).containsExactly("request");
    }

    @Test
    void aSuccessIsKeptInTheTransactionOfTheChange() throws Exception {
        MockHttpServletResponse response = send(post(null), answering(201, CREATED));

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(response.getContentAsString()).isEqualTo(CREATED);
        assertThat(events).containsExactly("begin", "short lock wait", "request", "flush", "finish", "commit");
        verify(store).finish(eq("u-1"), eq(KEY), eq(201), eq("application/json"),
                eq(CREATED.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void anUploadIsReceivedBeforeTheTransactionStarts() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/bugs/WEB-145/attachments") {
            @Override
            public Collection<Part> getParts() {
                events.add("parts");
                return List.of();
            }
        };
        request.setContentType("multipart/form-data; boundary=x");
        request.addHeader(IdempotencyFilter.HEADER, KEY);
        ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
        when(store.start(any(), any(), hash.capture(), any())).thenReturn(true);
        FilterChain controller = (req, res) -> {
            events.add("request");
            ((HttpServletResponse) res).setStatus(201);
        };

        send(request, controller);

        assertThat(events).containsExactly("parts", "begin", "short lock wait", "request", "flush", "finish",
                "commit");
        // The body of an upload isn't compared, as before.
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update("POST /api/bugs/WEB-145/attachments\n".getBytes(StandardCharsets.UTF_8));
        digest.update("multipart".getBytes(StandardCharsets.UTF_8));
        assertThat(hash.getValue()).isEqualTo(HexFormat.of().formatHex(digest.digest()));
    }

    @Test
    void anUploadThatCantBeReadIsLeftToTheController() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/bugs/WEB-145/attachments") {
            @Override
            public Collection<Part> getParts() {
                throw new IllegalStateException("The file is too large");
            }
        };
        request.setContentType("multipart/form-data; boundary=x");
        request.addHeader(IdempotencyFilter.HEADER, KEY);

        MockHttpServletResponse response = send(request, (req, res) -> {
            events.add("request");
            ((HttpServletResponse) res).setStatus(413);
        });

        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(events).containsExactly("begin", "short lock wait", "request", "rollback");
    }

    @Test
    void aSuccessThatCantBeKeptIsRolledBackAndNotSent() throws Exception {
        doThrow(new DataAccessResourceFailureException("Connection lost")).when(store)
                .finish(any(), any(), anyInt(), any(), any());

        MockHttpServletResponse response = send(post(null), answering(201, CREATED));

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getContentAsString()).contains("\"code\":\"server_error\"").doesNotContain("WEB-153");
        assertThat(events).containsExactly("begin", "short lock wait", "request", "flush", "rollback");
    }

    @Test
    void aWriteTheDatabaseRefusesAtTheEndIsAConflict() throws Exception {
        transactions.flushFailure = new DataIntegrityViolationException("Duplicate entry");

        MockHttpServletResponse response = send(post(null), answering(201, CREATED));

        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(response.getContentAsString()).contains("\"code\":\"write_conflict\"");
        assertThat(events).containsExactly("begin", "short lock wait", "request", "rollback");
        verify(store, never()).finish(any(), any(), anyInt(), any(), any());
    }

    @Test
    void aCommitThatFailsIsNotSentAsASuccess() throws Exception {
        transactions.commitFailure = new TransactionSystemException("Commit failed");

        MockHttpServletResponse response = send(post(null), answering(201, CREATED));

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getContentAsString()).doesNotContain("WEB-153");
    }

    @Test
    void anErrorIsSentAsItIsAndItsTransactionRolledBackQuietly() throws Exception {
        // A service that threw has already marked the shared transaction to be rolled back.
        FilterChain failing = (request, response) -> {
            transactions.current.rollbackOnly = true;
            answering(400, "{\"code\":\"validation_failed\"}").doFilter(request, response);
        };

        MockHttpServletResponse response = send(post(null), failing);

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentAsString()).isEqualTo("{\"code\":\"validation_failed\"}");
        assertThat(events).containsExactly("begin", "short lock wait", "request", "rollback");
        verify(store, never()).finish(any(), any(), anyInt(), any(), any());
    }

    @Test
    void aSuccessFromATransactionMarkedToBeRolledBackIsNotSent() throws Exception {
        FilterChain marked = (request, response) -> {
            transactions.current.rollbackOnly = true;
            answering(200, CREATED).doFilter(request, response);
        };

        MockHttpServletResponse response = send(post(null), marked);

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(events).containsExactly("begin", "short lock wait", "request", "rollback");
    }

    @Test
    void anExceptionFromTheRequestRollsBackAndGoesOn() throws Exception {
        FilterChain throwing = (request, response) -> {
            throw new IllegalStateException("Broken");
        };

        Throwable thrown = catchThrowable(() -> send(post(null), throwing));

        assertThat(thrown).isInstanceOf(IllegalStateException.class).hasMessage("Broken");
        assertThat(events).containsExactly("begin", "short lock wait", "rollback");
    }

    @Test
    void aRetryThatWaitedTooLongForTheFirstRequestIsAskedToTryAgain() throws Exception {
        when(store.start(any(), any(), any(), any())).thenThrow(new CannotAcquireLockException("Lock wait timeout"));

        MockHttpServletResponse response = send(post(null), answering(201, CREATED));

        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(response.getHeader("Retry-After")).isEqualTo("2");
        assertThat(response.getContentAsString()).contains("\"code\":\"idempotency_in_progress\"");
        assertThat(events).containsExactly("begin", "short lock wait", "rollback");
    }

    @Test
    void aDoneKeyIsReplayedWithoutRunningAgain() throws Exception {
        ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
        when(store.start(any(), any(), hash.capture(), any())).thenReturn(false);
        when(store.find("u-1", KEY)).thenAnswer(call -> Optional.of(new IdempotencyStore.Entry(hash.getValue(),
                IdempotencyStore.DONE, 201, "application/json", CREATED.getBytes(StandardCharsets.UTF_8),
                Instant.parse("2026-11-19T11:00:00Z"))));

        MockHttpServletResponse response = send(post(null), answering(201, "{\"key\":\"WEB-154\"}"));

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(response.getHeader(IdempotencyFilter.REPLAYED_HEADER)).isEqualTo("true");
        assertThat(response.getContentAsString()).isEqualTo(CREATED);
        assertThat(events).containsExactly("begin", "short lock wait", "rollback");
    }

    @Test
    void ifMatchIsPartOfTheRequestComparedButLeavesOtherRequestsAsBefore() throws Exception {
        ArgumentCaptor<String> hashes = ArgumentCaptor.forClass(String.class);
        when(store.start(any(), any(), hashes.capture(), any())).thenReturn(true);

        send(post(null), answering(201, CREATED));
        send(post("\"3\""), answering(201, CREATED));
        send(post(" \"3\" "), answering(201, CREATED));
        send(post("\"4\""), answering(201, CREATED));

        List<String> sent = hashes.getAllValues();
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update("POST /api/projects/p-web/tasks\n".getBytes(StandardCharsets.UTF_8));
        digest.update(BODY.getBytes(StandardCharsets.UTF_8));
        assertThat(sent.get(0)).isEqualTo(HexFormat.of().formatHex(digest.digest())); // as before If-Match counted
        assertThat(sent.get(1)).isNotEqualTo(sent.get(0)).isEqualTo(sent.get(2)).isNotEqualTo(sent.get(3));
    }

    /** A transaction manager that only records what happens. */
    private final class Transactions extends AbstractPlatformTransactionManager {

        Tx current;
        RuntimeException flushFailure;
        RuntimeException commitFailure;

        @Override
        protected Object doGetTransaction() {
            current = new Tx();
            return current;
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            events.add("begin");
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            if (commitFailure != null) {
                throw commitFailure;
            }
            events.add("commit");
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            events.add("rollback");
        }

        /** Like JPA's: can be marked to be rolled back by a joined transaction, and flushed. */
        final class Tx implements SmartTransactionObject {

            boolean rollbackOnly;

            @Override
            public boolean isRollbackOnly() {
                return rollbackOnly;
            }

            @Override
            public void flush() {
                if (flushFailure != null) {
                    throw flushFailure;
                }
                events.add("flush");
            }
        }
    }
}
