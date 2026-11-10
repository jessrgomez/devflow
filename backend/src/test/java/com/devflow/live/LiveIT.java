package com.devflow.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devflow.ApiIntegrationTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Live updates end to end: real sign-ins over HTTP, real WebSocket connections
 * to /api/live, and changes made through the REST API like the frontend does.
 * (No MockMvc csrf() helper here: it would swap the CSRF store real browsers need.)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LiveIT extends ApiIntegrationTest {

    private static final String ALEX = "alex.rivera@devflow.example"; // member
    private static final String PRIYA = "priya.natarajan@devflow.example"; // member
    private static final String SOFIA = "sofia.alvarez@devflow.example"; // manager
    private static final String DANIEL = "daniel.okafor@devflow.example"; // admin
    private static final String HANA = "hana.kim@devflow.example"; // viewer
    private static final long WAIT_SECONDS = 5;
    /** The Android app's pages (devflow.app-origins). */
    private static final String APP_ORIGIN = "https://localhost";

    @LocalServerPort
    private int port;

    @Autowired
    private JsonMapper json;

    private final List<Live> openConnections = new ArrayList<>();

    @AfterEach
    void closeConnections() {
        openConnections.forEach(Live::close);
    }

    @Test
    void signedOutBrowsersCantConnect() {
        Browser stranger = new Browser();
        assertThatThrownBy(() -> stranger.openLive(sameOrigin())).hasStackTraceContaining("401");
    }

    @Test
    void otherWebsitesCantConnectWithTheUsersCookie() throws Exception {
        Browser alex = signIn(ALEX);
        assertThatThrownBy(() -> alex.openLive("https://evil.example")).hasStackTraceContaining("403");
    }

    @Test
    void savedChangesReachEveryoneAndRefusedOnesNobody() throws Exception {
        Browser alex = signIn(ALEX);
        Browser sofia = signIn(SOFIA);
        Browser hana = signIn(HANA);
        Live alexLive = alex.openLive(sameOrigin());
        Live sofiaLive = sofia.openLive(sameOrigin());

        // The viewer's change is refused, so it is never announced: the next
        // event everyone gets is the manager's change that was saved.
        assertThat(hana.send("PATCH", "/api/tasks/t-142", "{\"status\": \"done\"}").statusCode()).isEqualTo(403);
        HttpResponse<String> saved = sofia.send("PATCH", "/api/tasks/t-142", "{\"status\": \"in_review\"}");
        assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);

        for (Live live : List.of(alexLive, sofiaLive)) {
            JsonNode event = live.next();
            assertThat(event.get("type").asString()).isEqualTo("task.saved");
            assertThat(event.get("projectId").asString()).isEqualTo("p-web");
            assertThat(event.at("/data/key").asString()).isEqualTo("WEB-142");
            assertThat(event.at("/data/status").asString()).isEqualTo("in_review");
        }
    }

    @Test
    void aProjectsChangesOnlyReachThoseWhoCanSeeIt() throws Exception {
        Browser alex = signIn(ALEX);
        Browser hana = signIn(HANA); // member of Customer Portal and Field Service, not Payments API
        Browser daniel = signIn(DANIEL); // admin: sees every project
        Live hanaLive = hana.openLive(sameOrigin());
        Live danielLive = daniel.openLive(sameOrigin());

        HttpResponse<String> payChange = alex.send("PATCH", "/api/tasks/t-p55", "{\"priority\": \"low\"}");
        assertThat(payChange.statusCode()).as(payChange.body()).isEqualTo(200);
        assertThat(danielLive.next().get("projectId").asString()).isEqualTo("p-pay");

        HttpResponse<String> webChange = alex.send("PATCH", "/api/tasks/t-142", "{\"priority\": \"low\"}");
        assertThat(webChange.statusCode()).as(webChange.body()).isEqualTo(200);
        // Hana's first event is the Customer Portal one: the Payments API change never reached her.
        JsonNode first = hanaLive.next();
        assertThat(first.get("projectId").asString()).isEqualTo("p-web");
        assertThat(first.at("/data/key").asString()).isEqualTo("WEB-142");
    }

    @Test
    void aPrivateChannelsMessagesOnlyReachItsMembers() throws Exception {
        Browser sofia = signIn(SOFIA);
        Live danielLive = signIn(DANIEL).openLive(sameOrigin()); // in #leads
        Live alexLive = signIn(ALEX).openLive(sameOrigin()); // on the project, not in #leads

        assertThat(sofia.send("POST", "/api/channels/c-web-leads/messages", "{\"body\": \"Staffing plan\"}")
                .statusCode()).isEqualTo(201);
        assertThat(sofia.send("POST", "/api/channels/c-web-general/messages", "{\"body\": \"Demo on Thursday\"}")
                .statusCode()).isEqualTo(201);

        assertThat(danielLive.next().at("/data/conversationId").asString()).isEqualTo("c-web-leads");
        // Alex's first event is the #general message: the private one never reached him.
        JsonNode first = alexLive.next();
        assertThat(first.get("type").asString()).isEqualTo("message.created");
        assertThat(first.at("/data/conversationId").asString()).isEqualTo("c-web-general");

        // Added to the channel, he's sent it; taken off again, he's told to drop it.
        assertThat(sofia.send("PUT", "/api/channels/c-web-leads/members", "{\"memberIds\": [\"u-4\", \"u-5\", \"u-1\"]}")
                .statusCode()).isEqualTo(200);
        JsonNode added = alexLive.next();
        assertThat(added.get("type").asString()).isEqualTo("channel.saved");
        assertThat(added.at("/data/name").asString()).isEqualTo("leads");
        assertThat(sofia.send("PUT", "/api/channels/c-web-leads/members", "{\"memberIds\": [\"u-4\", \"u-5\"]}")
                .statusCode()).isEqualTo(200);
        JsonNode removed = alexLive.next();
        assertThat(removed.get("type").asString()).isEqualTo("channel.removed");
        assertThat(removed.at("/data/id").asString()).isEqualTo("c-web-leads");
    }

    @Test
    void notificationsOnlyReachTheirRecipient() throws Exception {
        Live alexLive = signIn(ALEX).openLive(sameOrigin());
        Live priyaLive = signIn(PRIYA).openLive(sameOrigin());

        assertThat(signIn(SOFIA).send("PATCH", "/api/tasks/t-142", "{\"assigneeId\": \"u-2\"}").statusCode())
                .isEqualTo(200);

        JsonNode notification = priyaLive.next();
        assertThat(notification.get("type").asString()).isEqualTo("notification.created");
        assertThat(notification.at("/data/userId").asString()).isEqualTo("u-2");
        assertThat(notification.at("/data/target").asString()).isEqualTo("WEB-142");
        assertThat(notification.at("/data/actor/name").asString()).isEqualTo("Sofia Alvarez");
        assertThat(priyaLive.next().get("type").asString()).isEqualTo("task.saved");
        assertThat(alexLive.next().get("type").asString()).as("Alex isn't notified").isEqualTo("task.saved");
    }

    @Test
    void readStateOnlyGoesToTheReadersOtherTabs() throws Exception {
        Browser alex = signIn(ALEX);
        Live alexFirstTab = alex.openLive(sameOrigin());
        Live alexSecondTab = alex.openLive(sameOrigin());
        Live priyaLive = signIn(PRIYA).openLive(sameOrigin());

        assertThat(alex.send("PUT", "/api/channels/c-web-general/read", null).statusCode()).isEqualTo(200);
        assertThat(signIn(SOFIA).send("POST", "/api/channels/c-web-general/messages", "{\"body\": \"Standup in 5\"}")
                .statusCode()).isEqualTo(201);

        for (Live tab : List.of(alexFirstTab, alexSecondTab)) {
            JsonNode read = tab.next();
            assertThat(read.get("type").asString()).isEqualTo("conversation.read");
            assertThat(read.at("/data/type").asString()).isEqualTo("channel");
            assertThat(read.at("/data/id").asString()).isEqualTo("c-web-general");
            assertThat(tab.next().get("type").asString()).isEqualTo("message.created");
        }
        JsonNode message = priyaLive.next();
        assertThat(message.get("type").asString()).as("Priya doesn't get Alex's read state").isEqualTo("message.created");
        assertThat(message.at("/data/body").asString()).isEqualTo("Standup in 5");
        assertThat(message.at("/data/authorId").asString()).isEqualTo("u-4");
    }

    @Test
    void deactivatingSomeoneEndsTheirLiveConnection() throws Exception {
        Browser hana = signIn(HANA);
        Live hanaLive = hana.openLive(sameOrigin());

        assertThat(signIn(DANIEL).send("PATCH", "/api/admin/users/u-6", "{\"active\": false}").statusCode())
                .isEqualTo(200);

        assertThat(hanaLive.awaitClose().getCode()).isEqualTo(LiveConnections.SESSION_ENDED.getCode());
        assertThat(hana.send("GET", "/api/projects", null).statusCode()).isEqualTo(401);
    }

    @Test
    void aRoleChangeAsksTheBrowserToReadItsSessionAgain() throws Exception {
        Live hanaLive = signIn(HANA).openLive(sameOrigin());

        assertThat(signIn(DANIEL).send("PATCH", "/api/admin/users/u-6", "{\"role\": \"member\"}").statusCode())
                .isEqualTo(200);

        JsonNode saved = hanaLive.next();
        assertThat(saved.get("type").asString()).isEqualTo("user.saved");
        assertThat(saved.at("/data/role").asString()).isEqualTo("member");
        assertThat(saved.has("projectId")).as("workspace-wide, not in a project").isFalse();
        assertThat(hanaLive.next().get("type").asString()).isEqualTo("session.changed");
        assertThat(hanaLive.isOpen()).isTrue();
    }

    @Test
    void signingOutEndsOnlyThatSessionsConnections() throws Exception {
        Browser laptop = signIn(ALEX);
        Browser phone = signIn(ALEX);
        Live laptopLive = laptop.openLive(sameOrigin());
        Live phoneLive = phone.openLive(sameOrigin());

        assertThat(laptop.send("POST", "/api/auth/logout", null).statusCode()).isEqualTo(204);

        assertThat(laptopLive.awaitClose().getCode()).isEqualTo(LiveConnections.SESSION_ENDED.getCode());
        assertThat(signIn(SOFIA).send("PATCH", "/api/tasks/t-142", "{\"priority\": \"low\"}").statusCode())
                .isEqualTo(200);
        assertThat(phoneLive.next().at("/data/priority").asString()).isEqualTo("low");
    }

    @Test
    void theAppConnectsWithAOneTimeTicketNeverWithACookie() throws Exception {
        String access = phoneSignIn(ALEX).get("accessToken").asString();
        String ticket = liveTicket(access);
        Live phoneLive = openLiveWithTicket(ticket);

        assertThat(signIn(SOFIA).send("PATCH", "/api/tasks/t-142", "{\"priority\": \"low\"}").statusCode())
                .isEqualTo(200);
        JsonNode event = phoneLive.next();
        assertThat(event.get("type").asString()).isEqualTo("task.saved");
        assertThat(event.at("/data/priority").asString()).isEqualTo("low");

        // A ticket works once; none at all, or a browser's cookie from the app's pages, doesn't.
        assertThatThrownBy(() -> openLiveWithTicket(ticket)).hasStackTraceContaining("401");
        assertThatThrownBy(() -> openLiveWithTicket("made-up")).hasStackTraceContaining("401");
        Browser alex = signIn(ALEX);
        assertThatThrownBy(() -> alex.openLive(APP_ORIGIN)).hasStackTraceContaining("401");
    }

    @Test
    void signingOutAPhoneClosesItsLiveConnection() throws Exception {
        JsonNode phone = phoneSignIn(ALEX);
        JsonNode otherPhone = phoneSignIn(ALEX);
        Live phoneLive = openLiveWithTicket(liveTicket(phone.get("accessToken").asString()));
        Live otherLive = openLiveWithTicket(liveTicket(otherPhone.get("accessToken").asString()));

        HttpResponse<String> signedOut = phoneRequest("POST", "/api/auth/device/logout", null,
                "{\"refreshToken\": \"" + phone.get("refreshToken").asString() + "\"}");
        assertThat(signedOut.statusCode()).isEqualTo(204);

        assertThat(phoneLive.awaitClose().getCode()).isEqualTo(LiveConnections.SESSION_ENDED.getCode());
        assertThat(otherLive.isOpen()).isTrue();
    }

    private JsonNode phoneSignIn(String email) throws Exception {
        HttpResponse<String> response = phoneRequest("POST", "/api/auth/device/login", null,
                "{\"email\": \"" + email + "\", \"password\": \"" + DEMO_PASSWORD + "\", \"deviceName\": \"Pixel 8\"}");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return json.readTree(response.body());
    }

    private String liveTicket(String accessToken) throws Exception {
        HttpResponse<String> response = phoneRequest("POST", "/api/auth/device/live-ticket", accessToken, null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return json.readTree(response.body()).get("ticket").asString();
    }

    /** A request as the Android app sends it: its pages' origin, a token, no cookies. */
    private HttpResponse<String> phoneRequest(String method, String path, String accessToken, String body)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(sameOrigin() + path))
                .header("Accept", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        if (accessToken != null) {
            request.header("Authorization", "Bearer " + accessToken);
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private Live openLiveWithTicket(String ticket) throws Exception {
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.setOrigin(APP_ORIGIN);
        Live live = new Live();
        new StandardWebSocketClient()
                .execute(live, headers, URI.create("ws://localhost:" + port + LiveConfig.PATH + "?ticket=" + ticket))
                .get(WAIT_SECONDS, TimeUnit.SECONDS);
        openConnections.add(live);
        return live;
    }

    private Browser signIn(String email) throws Exception {
        Browser browser = new Browser();
        browser.send("GET", "/api/auth/session", null); // issues the XSRF-TOKEN cookie
        HttpResponse<String> response = browser.send("POST", "/api/auth/login",
                "{\"email\": \"" + email + "\", \"password\": \"" + DEMO_PASSWORD + "\"}");
        assertThat(response.statusCode()).as("signing in as " + email).isEqualTo(200);
        return browser;
    }

    private String sameOrigin() {
        return "http://localhost:" + port;
    }

    /** One browser: its own cookies, sending the CSRF token like the frontend does. */
    private final class Browser {

        private final HttpClient http = HttpClient.newHttpClient();
        private final Map<String, String> cookies = new LinkedHashMap<>();

        HttpResponse<String> send(String method, String path, String body) throws Exception {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(sameOrigin() + path))
                    .header("Accept", "application/json")
                    .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofString(body));
            if (body != null) {
                request.header("Content-Type", "application/json");
            }
            if (!cookies.isEmpty()) {
                request.header("Cookie", cookieHeader());
            }
            if (cookies.containsKey("XSRF-TOKEN")) {
                request.header("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN"));
            }
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            for (String setCookie : response.headers().allValues("Set-Cookie")) {
                String[] pair = setCookie.split(";", 2)[0].split("=", 2);
                if (pair[1].isEmpty() || setCookie.contains("Max-Age=0")) {
                    cookies.remove(pair[0]);
                } else {
                    cookies.put(pair[0], pair[1]);
                }
            }
            return response;
        }

        Live openLive(String origin) throws Exception {
            WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
            headers.setOrigin(origin);
            if (!cookies.isEmpty()) {
                headers.add("Cookie", cookieHeader());
            }
            Live live = new Live();
            new StandardWebSocketClient()
                    .execute(live, headers, URI.create("ws://localhost:" + port + LiveConfig.PATH))
                    .get(WAIT_SECONDS, TimeUnit.SECONDS);
            openConnections.add(live);
            return live;
        }

        private String cookieHeader() {
            return cookies.entrySet().stream().map(entry -> entry.getKey() + "=" + entry.getValue())
                    .collect(Collectors.joining("; "));
        }
    }

    /** One open /api/live connection: the frames it received and how it closed. */
    private final class Live extends TextWebSocketHandler {

        private final BlockingQueue<String> frames = new LinkedBlockingQueue<>();
        private final CompletableFuture<CloseStatus> closed = new CompletableFuture<>();
        private volatile WebSocketSession session;

        @Override
        public void afterConnectionEstablished(WebSocketSession session) {
            this.session = session;
        }

        @Override
        protected void handleTextMessage(WebSocketSession session, TextMessage message) {
            frames.add(message.getPayload());
        }

        @Override
        public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
            closed.complete(status);
        }

        /** The next event, skipping the keep-alive pings. */
        JsonNode next() throws Exception {
            while (true) {
                String frame = frames.poll(WAIT_SECONDS, TimeUnit.SECONDS);
                assertThat(frame).as("an event within " + WAIT_SECONDS + " seconds").isNotNull();
                JsonNode event = json.readTree(frame);
                if (!"ping".equals(event.get("type").asString())) {
                    return event;
                }
            }
        }

        CloseStatus awaitClose() throws Exception {
            return closed.get(WAIT_SECONDS, TimeUnit.SECONDS);
        }

        boolean isOpen() {
            return session != null && session.isOpen();
        }

        void close() {
            try {
                if (isOpen()) {
                    session.close();
                }
            } catch (Exception ignored) {
                // Already closed by the server.
            }
        }
    }
}
