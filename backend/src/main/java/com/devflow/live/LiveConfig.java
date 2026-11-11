package com.devflow.live;

import com.devflow.common.DevflowProperties;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * GET /api/live opens the live-updates WebSocket. It sits under /api, so it
 * needs a signed-in session like every other API call (SecurityConfig).
 *
 * Other websites must not open it with the user's cookie and read their data,
 * so only pages from this origin (the Vite dev server passes the browser's
 * Host along) or from devflow.cors-allowed-origins may connect. The Android app
 * (devflow.app-origins) connects with a one-time ticket instead of a cookie (LiveTickets).
 */
@Configuration
@EnableWebSocket
@EnableScheduling
public class LiveConfig implements WebSocketConfigurer {

    public static final String PATH = "/api/live";

    private final LiveConnections connections;
    private final DevflowProperties properties;

    public LiveConfig(LiveConnections connections, DevflowProperties properties) {
        this.connections = connections;
        this.properties = properties;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        List<String> origins = new ArrayList<>(properties.corsAllowedOrigins());
        origins.addAll(properties.appOrigins()); // with a ticket only (LiveHandshake)
        registry.addHandler(connections, PATH)
                .addInterceptors(new LiveHandshake(properties.appOrigins()))
                .setAllowedOrigins(origins.toArray(String[]::new));
    }
}
