package com.devflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.util.List;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Base for the integration tests: the whole app on MySQL with the demo data,
 * called through MockMvc. Every test starts from a freshly migrated database.
 *
 * Requests made with the helpers below are signed in as Alex Rivera (u-1, a
 * member) unless a test calls {@link #actAs(String)}, and changes carry a valid
 * CSRF token. AuthIT tests real sign-in, sessions and CSRF separately.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"demo", "it"})
public abstract class ApiIntegrationTest {

    /** The password of every demo account (see db/demo/V2_1__demo_accounts.sql). */
    protected static final String DEMO_PASSWORD = "DevFlow-demo-2026";

    /** Demo people by role. */
    protected static final String MEMBER = "u-1";
    protected static final String MANAGER = "u-4";
    protected static final String ADMIN = "u-5";
    protected static final String VIEWER = "u-6";

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    private Flyway flyway;

    @Autowired
    private DataSource dataSource;

    private String actingUserId;

    @BeforeEach
    void resetDatabase() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            // Cleaning drops every table, so refuse anything but a test database.
            assertThat(connection.getCatalog()).as("integration tests only run on a *_test database").endsWith("_test");
        }
        flyway.clean();
        flyway.migrate();
        actingUserId = MEMBER;
    }

    /** Makes the following helper requests as this user; null means signed out. */
    protected void actAs(String userId) {
        actingUserId = userId;
    }

    /** A session for the acting user, for requests built by hand (multipart, downloads...). */
    protected RequestPostProcessor signedIn() {
        if (actingUserId == null) {
            return request -> request;
        }
        return authentication(UsernamePasswordAuthenticationToken.authenticated(actingUserId, null, List.of()));
    }

    protected ResultActions getJson(String url) throws Exception {
        return mvc.perform(get(url).with(signedIn()));
    }

    protected ResultActions postJson(String url, String json) throws Exception {
        return mvc.perform(post(url).with(signedIn()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    protected ResultActions patchJson(String url, String json) throws Exception {
        return mvc.perform(patch(url).with(signedIn()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    protected ResultActions putJson(String url, String json) throws Exception {
        return mvc.perform(put(url).with(signedIn()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    protected ResultActions putEmpty(String url) throws Exception {
        return mvc.perform(put(url).with(signedIn()).with(csrf()));
    }

    protected ResultActions deleteRequest(String url) throws Exception {
        return mvc.perform(delete(url).with(signedIn()).with(csrf()));
    }

    protected ResultActions postEmpty(String url) throws Exception {
        return mvc.perform(post(url).with(signedIn()).with(csrf()));
    }

    /** Signs in for real (POST /api/auth/login) and returns the new session. */
    protected MockHttpSession signIn(String email, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"" + email + "\", \"password\": \"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    protected int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }
}
