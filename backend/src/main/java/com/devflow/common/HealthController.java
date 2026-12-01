package com.devflow.common;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /api/health for load balancers, Docker and uptime checks (no sign-in):
 * 200 { status: "up" } when the API can reach the database, 503 otherwise.
 * Both say which environment this is ({@code environment}: dev, uat, prod, test; see EnvironmentGuard),
 * so the Android app can refuse a server that isn't the one it was built for.
 */
@RestController
public class HealthController {

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);

    private final JdbcTemplate jdbc;
    private final String environment;

    public HealthController(JdbcTemplate jdbc, @Value("${devflow.environment}") String environment) {
        this.jdbc = jdbc;
        this.environment = environment;
    }

    @GetMapping("/api/health")
    public ResponseEntity<Map<String, String>> health() {
        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
            return ResponseEntity.ok(Map.of("status", "up", "environment", environment));
        } catch (DataAccessException e) {
            log.warn("Health check: the database can't be reached", e);
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("status", "down", "environment", environment));
        }
    }
}
