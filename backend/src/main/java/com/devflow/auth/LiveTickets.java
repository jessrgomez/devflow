package com.devflow.auth;

import com.devflow.common.TimeSource;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * One-time tickets for the app's live connection. A WebSocket opened from a web page can't send an
 * Authorization header, so the app first asks for a ticket with its access token
 * (POST /api/auth/device/live-ticket), then opens /api/live?ticket=... within 30 seconds. A ticket
 * works once.
 *
 * Kept in memory, like LoginThrottle: enough for a single API server.
 */
@Component
public class LiveTickets {

    static final Duration LIFETIME = Duration.ofSeconds(30);
    private static final int CLEANUP_THRESHOLD = 1_000;

    private record Ticket(String sessionId, Instant expiresAt) {
    }

    private final Map<String, Ticket> tickets = new ConcurrentHashMap<>();
    /** One ticket per phone at a time: a new one replaces the one before, so the map stays small. */
    private final Map<String, String> ticketBySession = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final TimeSource time;
    private final DeviceSessions sessions;

    public LiveTickets(TimeSource time, DeviceSessions sessions) {
        this.time = time;
        this.sessions = sessions;
    }

    /** A new ticket for this phone's sign-in. */
    public String issue(String sessionId) {
        Instant now = time.now();
        if (tickets.size() > CLEANUP_THRESHOLD) {
            tickets.values().removeIf(ticket -> !now.isBefore(ticket.expiresAt()));
            ticketBySession.values().removeIf(ticket -> !tickets.containsKey(ticket));
        }
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tickets.put(ticket, new Ticket(sessionId, now.plus(LIFETIME)));
        String replaced = ticketBySession.put(sessionId, ticket);
        if (replaced != null) {
            tickets.remove(replaced);
        }
        return ticket;
    }

    /** Uses up a ticket: the sign-in it was issued to, if the ticket is fresh and the sign-in still works. */
    public Optional<DeviceSessions.Active> redeem(String ticket) {
        Ticket found = ticket == null ? null : tickets.remove(ticket);
        if (found != null) {
            ticketBySession.remove(found.sessionId(), ticket);
        }
        if (found == null || !time.now().isBefore(found.expiresAt())) {
            return Optional.empty();
        }
        return sessions.findActive(found.sessionId());
    }
}
