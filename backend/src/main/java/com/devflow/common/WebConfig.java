package com.devflow.common;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.StdSerializer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    /*
     * Timestamps go out exactly like JavaScript's toISOString(): UTC with three
     * decimals ("2026-10-27T09:15:00.000Z"). The frontend compares ISO strings
     * as text, which only sorts correctly when they all have the same length.
     */
    private static final DateTimeFormatter TIMESTAMP_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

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

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        // Credentials: the session cookie is sent along. Only the origins listed here may do that.
        registry.addMapping("/api/**")
                .allowedOrigins(properties.corsAllowedOrigins().toArray(String[]::new))
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE")
                // Any request header (If-Match, Idempotency-Key included); these answer headers are readable too.
                .exposedHeaders(IdempotencyFilter.REPLAYED_HEADER, "Retry-After")
                .allowCredentials(true);
    }
}
