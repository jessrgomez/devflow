package com.devflow.common;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The "devflow.*" settings in application.yml.
 *
 * @param corsAllowedOrigins browser origins allowed to call the API directly (the Vite dev server)
 * @param appOrigins         origins of the Android app's own pages, which call the API with tokens,
 *                           never with cookies (DeviceSessions)
 * @param secureCookies      mark the session and CSRF cookies "Secure" (only sent over HTTPS)
 * @param bootstrapAdmin     the first admin account, created on startup when there is no admin yet
 * @param staticDir          the built frontend to serve on the same origin, or null (API only)
 * @param integrations       secrets for GitHub and CI; a missing one turns its endpoint off
 */
@ConfigurationProperties("devflow")
public record DevflowProperties(List<String> corsAllowedOrigins, List<String> appOrigins, boolean secureCookies,
        BootstrapAdmin bootstrapAdmin, String staticDir, Integrations integrations) {

    public DevflowProperties {
        corsAllowedOrigins = corsAllowedOrigins == null ? List.of() : List.copyOf(corsAllowedOrigins);
        appOrigins = appOrigins == null ? List.of() : List.copyOf(appOrigins);
        bootstrapAdmin = bootstrapAdmin == null ? new BootstrapAdmin(null, null, null) : bootstrapAdmin;
        staticDir = staticDir == null || staticDir.isBlank() ? null : staticDir;
        integrations = integrations == null ? new Integrations(null, null) : integrations;
    }

    public record BootstrapAdmin(String email, String password, String name) {

        public boolean isConfigured() {
            return email != null && !email.isBlank() && password != null && !password.isEmpty();
        }
    }

    /** Blank means "not set up". A secret that is set must be long enough to be hard to guess. */
    public record Integrations(String githubWebhookSecret, String deployToken) {

        static final int SECRET_MIN = 20;

        public Integrations {
            githubWebhookSecret = secret("DEVFLOW_GITHUB_WEBHOOK_SECRET", githubWebhookSecret);
            deployToken = secret("DEVFLOW_DEPLOY_TOKEN", deployToken);
        }

        private static String secret(String name, String value) {
            if (value == null || value.isBlank()) {
                return null;
            }
            if (value.length() < SECRET_MIN) {
                throw new IllegalArgumentException(name + " must be at least " + SECRET_MIN
                        + " characters (for example: openssl rand -hex 32).");
            }
            return value;
        }
    }
}
