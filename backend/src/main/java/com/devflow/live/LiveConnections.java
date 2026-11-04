package com.devflow.live;

import com.devflow.auth.ProjectPermission;
import com.devflow.auth.ProjectPermissions;
import com.devflow.auth.SessionCheck;
import com.devflow.project.ProjectRepository;
import com.devflow.user.User;
import com.devflow.user.UserRepository;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.servlet.http.HttpSessionEvent;
import jakarta.servlet.http.HttpSessionListener;
import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.json.JsonMapper;

/**
 * The open browser connections to /api/live, and sending events to them.
 *
 * - Push only: browsers make changes through the REST API and never send here.
 * - Each connection has its own outbox (one virtual thread), so events arrive in
 *   order and a slow browser can't hold up the others. A browser that falls too
 *   far behind is disconnected; it reconnects and reloads what it shows.
 * - A connection belongs to one signed-in session. It is closed with code 4401
 *   when that session ends: sign-out, timeout, deactivation, or a password change.
 * - A "ping" every 25 seconds keeps proxies from closing a quiet connection and
 *   lets the browser notice a connection that silently died.
 */
@Component
public class LiveConnections extends TextWebSocketHandler implements HttpSessionListener {

    /** The browser should check its session: it ended, or it's still fine and can reconnect. */
    static final CloseStatus SESSION_ENDED = new CloseStatus(4401, "Session ended");
    static final CloseStatus TOO_SLOW = CloseStatus.SESSION_NOT_RELIABLE.withReason("Too far behind");
    static final int MAX_QUEUED_MESSAGES = 500;
    private static final String PING = "{\"type\":\"ping\"}";
    private static final String SESSION_CHANGED = "{\"type\":\"session.changed\"}";
    private static final Logger log = LoggerFactory.getLogger(LiveConnections.class);

    /** The JSON frame: { type, projectId?, data? }. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Frame(String type, String projectId, Object data) {
    }

    private static final class Connection {
        final WebSocketSession socket;
        final String userId;
        final Authentication session;
        final String httpSessionId;
        final ExecutorService outbox =
                Executors.newSingleThreadExecutor(Thread.ofVirtual().name("live-send").factory());
        final AtomicInteger queued = new AtomicInteger();

        Connection(WebSocketSession socket) {
            this.socket = socket;
            this.userId = (String) socket.getAttributes().get(LiveHandshake.USER_ID);
            this.session = (Authentication) socket.getAttributes().get(LiveHandshake.AUTHENTICATION);
            this.httpSessionId = (String) socket.getAttributes().get(LiveHandshake.HTTP_SESSION_ID);
        }
    }

    private final Map<String, Connection> connections = new ConcurrentHashMap<>();
    private final UserRepository users;
    private final ProjectRepository projects;
    private final JsonMapper json;

    public LiveConnections(UserRepository users, ProjectRepository projects, JsonMapper json) {
        this.users = users;
        this.projects = projects;
        this.json = json;
    }

    /** How many browsers are connected (for tests and diagnostics). */
    public int count() {
        return connections.size();
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession socket) {
        connections.put(socket.getId(), new Connection(socket));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession socket, CloseStatus status) {
        Connection connection = connections.remove(socket.getId());
        if (connection != null) {
            connection.outbox.shutdown();
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession socket, TextMessage message) {
        // Push only: anything a browser sends is ignored.
    }

    @Override
    public void handleTransportError(WebSocketSession socket, Throwable error) {
        close(connections.get(socket.getId()), CloseStatus.SERVER_ERROR);
    }

    @TransactionalEventListener(fallbackExecution = true)
    void deliver(LiveEvent event) {
        String frame = json.writeValueAsString(new Frame(event.type(), event.projectId(), event.data()));
        Predicate<String> mayReceive = audience(event);
        for (Connection connection : connections.values()) {
            if ((event.recipientId() == null || event.recipientId().equals(connection.userId))
                    && mayReceive.test(connection.userId)) {
                send(connection, frame);
            }
        }
    }

    /**
     * Who may receive a project's change: the people who can see the project (its members, and
     * admins and managers, who see every project; see AccessPolicy). Workspace-wide changes and
     * changes addressed to one person go to them as before.
     */
    private Predicate<String> audience(LiveEvent event) {
        if (event.projectId() == null || event.recipientId() != null) {
            return userId -> true;
        }
        Set<String> members = Set.copyOf(projects.findMemberIds(event.projectId()));
        Map<String, User> accounts = users.findAllByIdAsMap(connections.values().stream()
                .map(connection -> connection.userId).distinct().toList());
        Predicate<String> seesProject = userId -> accounts.containsKey(userId) && ProjectPermissions.of(
                accounts.get(userId).getRole(), members.contains(userId), null).contains(ProjectPermission.VIEW);
        // A private channel's messages: its members only, and only while they can see the project.
        return event.audienceIds() == null ? seesProject
                : userId -> event.audienceIds().contains(userId) && seesProject.test(userId);
    }

    @TransactionalEventListener(fallbackExecution = true)
    void recheck(LiveEvent.AccountChanged event) {
        User account = users.findById(event.userId()).orElse(null);
        for (Connection connection : connections.values()) {
            if (!connection.userId.equals(event.userId())) {
                continue;
            }
            if (SessionCheck.isStillValid(account, connection.session)) {
                send(connection, SESSION_CHANGED);
            } else {
                close(connection, SESSION_ENDED);
            }
        }
    }

    /** Sign-out or timeout: the HTTP session is gone, so are its live connections. */
    @Override
    public void sessionDestroyed(HttpSessionEvent event) {
        String sessionId = event.getSession().getId();
        connections.values().stream()
                .filter(connection -> Objects.equals(connection.httpSessionId, sessionId))
                .forEach(connection -> close(connection, SESSION_ENDED));
    }

    @Scheduled(fixedRate = 25, timeUnit = TimeUnit.SECONDS)
    void ping() {
        connections.values().forEach(connection -> send(connection, PING));
    }

    private void send(Connection connection, String frame) {
        if (connection.queued.incrementAndGet() > MAX_QUEUED_MESSAGES) {
            close(connection, TOO_SLOW);
            return;
        }
        try {
            connection.outbox.execute(() -> {
                try {
                    if (connection.socket.isOpen()) {
                        connection.socket.sendMessage(new TextMessage(frame));
                    }
                } catch (IOException | IllegalStateException e) {
                    close(connection, CloseStatus.SESSION_NOT_RELIABLE);
                } finally {
                    connection.queued.decrementAndGet();
                }
            });
        } catch (RejectedExecutionException closing) {
            // The connection is closing; nothing more is sent to it.
        }
    }

    private void close(Connection connection, CloseStatus status) {
        if (connection == null || connections.remove(connection.socket.getId()) == null) {
            return;
        }
        connection.outbox.shutdown();
        try {
            connection.socket.close(status);
        } catch (IOException e) {
            log.debug("Live connection {} was already gone", connection.socket.getId(), e);
        }
    }
}
