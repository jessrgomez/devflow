package com.devflow.live;

import com.devflow.auth.ProjectPermission;
import com.devflow.auth.ProjectPermissions;
import com.devflow.auth.RoleGrants;
import com.devflow.auth.RoleGrantsStore;
import com.devflow.project.Project;
import com.devflow.task.TaskResponse;
import java.util.HashMap;
import com.devflow.chat.ChatResponses.MessageResponse;
import com.devflow.project.ProjectRole;
import java.util.Arrays;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import com.devflow.auth.DeviceSessions;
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
 * - A connection belongs to one signed-in session: a browser's, or a phone's
 *   (DeviceSessions). It is closed with code 4401 when that session ends:
 *   sign-out, timeout, deactivation, or a password change.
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
        /** The phone's sign-in (DeviceSessions), for connections from the Android app; else null. */
        final String deviceSessionId;
        final ExecutorService outbox =
                Executors.newSingleThreadExecutor(Thread.ofVirtual().name("live-send").factory());
        final AtomicInteger queued = new AtomicInteger();

        Connection(WebSocketSession socket) {
            this.socket = socket;
            this.userId = (String) socket.getAttributes().get(LiveHandshake.USER_ID);
            this.session = (Authentication) socket.getAttributes().get(LiveHandshake.AUTHENTICATION);
            this.httpSessionId = (String) socket.getAttributes().get(LiveHandshake.HTTP_SESSION_ID);
            this.deviceSessionId = (String) socket.getAttributes().get(LiveHandshake.DEVICE_SESSION_ID);
        }
    }

    private final Map<String, Connection> connections = new ConcurrentHashMap<>();
    private final UserRepository users;
    private final ProjectRepository projects;
    private final JsonMapper json;

    private final RoleGrantsStore grants;
    private final JdbcTemplate jdbc;

    private final DeviceSessions deviceSessions;

    public LiveConnections(UserRepository users, ProjectRepository projects, JsonMapper json, RoleGrantsStore grants,
            JdbcTemplate jdbc, DeviceSessions deviceSessions) {
        this.deviceSessions = deviceSessions;
        this.users = users;
        this.projects = projects;
        this.json = json;
        this.grants = grants;
        this.jdbc = jdbc;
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
     * admins, who see every project; see AccessPolicy) and the module it belongs to (see
     * {@link #viewFor}). Workspace-wide changes and changes addressed to one person go to them as
     * before.
     */
    private Predicate<String> audience(LiveEvent event) {
        if (event.projectId() == null || event.recipientId() != null) {
            return userId -> true;
        }
        // Plain queries (this runs after the change's transaction has committed, on its connection).
        Map<String, ProjectPermissions.Membership> memberships = membershipsOf(event.projectId());
        List<ProjectPermission> views = viewsFor(event);
        RoleGrants matrix = grants.load();
        Map<String, User> accounts = users.findAllByIdAsMap(connections.values().stream()
                .map(connection -> connection.userId).distinct().toList());
        Predicate<String> seesProject = userId -> {
            if (!accounts.containsKey(userId)) {
                return false;
            }
            ProjectPermissions.Result access = ProjectPermissions.calculate(matrix, accounts.get(userId).getRole(),
                    memberships.getOrDefault(userId, ProjectPermissions.Membership.none()));
            return views.stream().allMatch(access::has);
        };
        // A private channel's messages: its members only, and only while they can see the project.
        return event.audienceIds() == null ? seesProject
                : userId -> event.audienceIds().contains(userId) && seesProject.test(userId);
    }

    /** The project's members, their project role and restrictions, by user id. */
    private Map<String, ProjectPermissions.Membership> membershipsOf(String projectId) {
        Map<String, ProjectPermissions.Membership> byUser = new HashMap<>();
        jdbc.query("select user_id, project_role, restrictions from project_members where project_id = ?", row -> {
            String restrictions = row.getString("restrictions");
            byUser.put(row.getString("user_id"), ProjectPermissions.Membership.of(
                    ProjectRole.fromValue(row.getString("project_role")).orElse(null),
                    restrictions == null ? java.util.Set.of() : Arrays.stream(restrictions.split(","))
                            .map(ProjectPermission::fromValue).flatMap(java.util.Optional::stream)
                            .collect(java.util.stream.Collectors.toSet())));
        }, projectId);
        return byUser;
    }

    /**
     * The view keys a project event needs: its module's (viewFor), and for a bug's discussion or a
     * Git link on a bug also bugs.view.
     */
    private List<ProjectPermission> viewsFor(LiveEvent event) {
        ProjectPermission view = viewFor(event);
        String taskId = null;
        if (event.data() instanceof MessageResponse message && "ticket".equals(message.conversationType())) {
            taskId = message.conversationId();
        } else if (event.data() instanceof com.devflow.integration.GitLinkResponse link) {
            taskId = link.taskId();
        }
        if (taskId != null && jdbc.queryForList("select type from tasks where id = ?", String.class, taskId)
                .contains("bug")) {
            return List.of(view, ProjectPermission.VIEW_BUGS);
        }
        return List.of(view);
    }

    /**
     * The view key a project event needs: chat events Team Chat's, QA events the QA Center's,
     * releases, deployments and Git links Releases', bugs (also a bug saved as a task) Issues &
     * Bugs'; the rest (tasks, the project itself) projects.view.
     */
    static ProjectPermission viewFor(LiveEvent event) {
        String type = event.type();
        if (type.startsWith("channel.") || type.startsWith("message.")) {
            return ProjectPermission.VIEW_CHAT;
        }
        if (type.startsWith("testCase.") || type.startsWith("testResult.")) {
            return ProjectPermission.VIEW_QA;
        }
        if (type.startsWith("meeting.") || type.startsWith("call.")) {
            return ProjectPermission.VIEW_MEETINGS;
        }
        if (type.startsWith("release.") || type.startsWith("deployment.") || type.startsWith("git.")) {
            return ProjectPermission.VIEW_RELEASES;
        }
        if (type.startsWith("bug.") || (event.data() instanceof TaskResponse task && "bug".equals(task.type()))) {
            return ProjectPermission.VIEW_BUGS;
        }
        return ProjectPermission.VIEW;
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

    /** Phones signed out (sign-out, other devices signed out, password changed...): their connections close. */
    @TransactionalEventListener(fallbackExecution = true)
    void deviceSessionsEnded(LiveEvent.DeviceSessionsEnded event) {
        connections.values().stream()
                .filter(connection -> connection.deviceSessionId != null
                        && event.sessionIds().contains(connection.deviceSessionId))
                .forEach(connection -> close(connection, SESSION_ENDED));
    }

    /**
     * A phone's sign-in can also simply run out (unused for 7 days, or 30 days old) while its
     * connection stays open: checked every few minutes, like a browser session's timeout.
     */
    @Scheduled(fixedRate = 5, initialDelay = 5, timeUnit = TimeUnit.MINUTES)
    void closeEndedDeviceSessions() {
        List<String> open = connections.values().stream().map(connection -> connection.deviceSessionId)
                .filter(Objects::nonNull).distinct().toList();
        if (open.isEmpty()) {
            return;
        }
        List<String> ended = deviceSessions.endedAmong(open);
        connections.values().stream()
                .filter(connection -> connection.deviceSessionId != null && ended.contains(connection.deviceSessionId))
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
