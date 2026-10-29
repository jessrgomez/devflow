package com.devflow.common;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The "devflow.*" settings in application.yml.
 *
 * @param corsAllowedOrigins browser origins allowed to call the API directly (the Vite dev server)
 * @param secureCookies      mark the session and CSRF cookies "Secure" (only sent over HTTPS)
 * @param bootstrapAdmin     the first admin account, created on startup when there is no admin yet
 */
@ConfigurationProperties("devflow")
public record DevflowProperties(List<String> corsAllowedOrigins, boolean secureCookies,
        BootstrapAdmin bootstrapAdmin) {

    public DevflowProperties {
        corsAllowedOrigins = corsAllowedOrigins == null ? List.of() : List.copyOf(corsAllowedOrigins);
        bootstrapAdmin = bootstrapAdmin == null ? new BootstrapAdmin(null, null, null) : bootstrapAdmin;
    }

    public record BootstrapAdmin(String email, String password, String name) {

        public boolean isConfigured() {
            return email != null && !email.isBlank() && password != null && !password.isEmpty();
        }
    }
}
