package com.devflow.common;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.StdSerializer;

@Configuration
public class WebConfig {

    /*
     * Timestamps go out exactly like JavaScript's toISOString(): UTC with three
     * decimals ("2026-10-27T09:15:00.000Z"). The frontend compares ISO strings
     * as text, which only sorts correctly when they all have the same length.
     */
    private static final DateTimeFormatter TIMESTAMP_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    private static final List<String> METHODS = List.of("GET", "POST", "PUT", "PATCH", "DELETE");
    /** Answer headers the pages may read. */
    private static final List<String> EXPOSED_HEADERS = List.of(IdempotencyFilter.REPLAYED_HEADER, "Retry-After");

    private final DevflowProperties properties;

    public WebConfig(DevflowProperties properties) {
        this.properties = properties;
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    JacksonModule timestampModule() {
        SimpleModule module = new SimpleModule("devflow-timestamps");
        module.addSerializer(Instant.class, new StdSerializer<>(Instant.class) {
            @Override
            public void serialize(Instant value, JsonGenerator generator, SerializationContext context) {
                generator.writeString(TIMESTAMP_FORMAT.format(value));
            }
        });
        return module;
    }

    /**
     * Who may call the API from another origin (Spring Security applies it, SecurityConfig):
     *
     * - The listed web origins (the Vite dev server) with credentials: the session cookie goes along.
     * - The Android app's pages (devflow.app-origins) without credentials: they send their token in
     *   the Authorization header, and no cookie is accepted from them.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration web = new CorsConfiguration();
        web.setAllowedOrigins(properties.corsAllowedOrigins());
        web.setAllowedMethods(METHODS);
        web.addAllowedHeader("*"); // If-Match, Idempotency-Key and Recorded-At included
        web.setExposedHeaders(EXPOSED_HEADERS);
        web.setAllowCredentials(true);
        web.setMaxAge(1800L);

        CorsConfiguration app = new CorsConfiguration();
        app.setAllowedOrigins(properties.appOrigins());
        app.setAllowedMethods(METHODS);
        app.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", IdempotencyFilter.HEADER, "If-Match",
                "Recorded-At"));
        app.setExposedHeaders(EXPOSED_HEADERS);
        app.setAllowCredentials(false);
        app.setMaxAge(1800L);

        return request -> {
            if (!request.getRequestURI().substring(request.getContextPath().length()).startsWith("/api/")) {
                return null;
            }
            String origin = request.getHeader("Origin");
            return origin != null && properties.appOrigins().contains(origin) ? app : web;
        };
    }
}
