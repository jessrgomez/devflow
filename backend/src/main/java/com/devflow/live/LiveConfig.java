package com.devflow.live;

import com.devflow.common.DevflowProperties;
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
 * Host along) or from devflow.cors-allowed-origins may connect.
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
        registry.addHandler(connections, PATH)
                .addInterceptors(new LiveHandshake())
                .setAllowedOrigins(properties.corsAllowedOrigins().toArray(String[]::new));
    }
}
