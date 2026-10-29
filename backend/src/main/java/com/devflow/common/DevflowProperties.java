package com.devflow.common;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** The "devflow.*" settings in application.yml. */
@ConfigurationProperties("devflow")
public record DevflowProperties(String currentUserId, List<String> corsAllowedOrigins) {

    public DevflowProperties {
        corsAllowedOrigins = corsAllowedOrigins == null ? List.of() : List.copyOf(corsAllowedOrigins);
    }
}
