package com.devflow.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;

/** Real sign-in through /api/auth: sessions, CSRF, throttling and signing out. */
class AuthIT extends ApiIntegrationTest {

    private static final String ALEX = "alex.rivera@devflow.example";

    @Autowired
    private LoginThrottle throttle;

    @BeforeEach
    void forgetFailedAttempts() {
        throttle.clear();
    }

    @Test
    void theApiNeedsASignedInSession() throws Exception {
        mvc.perform(get("/api/projects"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(ProblemResponses.SIGN_IN_MESSAGE));
        mvc.perform(get("/api/users")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/projects/p-web/tasks").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void wrongPasswordsUnknownEmailsAndDeactivatedAccountsGetTheSameAnswer() throws Exception {
        attempt(ALEX, "not-the-password").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(AuthService.WRONG_CREDENTIALS));
        attempt("nobody@devflow.example", DEMO_PASSWORD).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(AuthService.WRONG_CREDENTIALS));

        jdbc.update("update users set active = false where id = 'u-2'");
        attempt("priya.natarajan@devflow.example", DEMO_PASSWORD).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(AuthService.WRONG_CREDENTIALS));

        attempt("", "").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").value("Enter your email address."))
                .andExpect(jsonPath("$.errors.password").value("Enter your password."));
    }

    @Test
    void fiveWrongPasswordsLockTheEmailForAWhile() throws Exception {
        for (int i = 0; i < LoginThrottle.MAX_FAILURES; i++) {
            attempt(ALEX, "wrong-password-" + i).andExpect(status().isUnauthorized());
        }
        // Even the right password is refused now, so guessing can't continue.
        attempt(ALEX, DEMO_PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.detail").value("Too many sign-in attempts. Try again in 15 minutes."));
        // Other people aren't affected.
        attempt("sofia.alvarez@devflow.example", DEMO_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void signingOutEndsTheSession() throws Exception {
        MockHttpSession session = signIn(ALEX, DEMO_PASSWORD);
        mvc.perform(post("/api/auth/logout").session(session).with(csrf())).andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
        mvc.perform(get("/api/auth/session")).andExpect(jsonPath("$.authenticated").value(false));
    }

    @Test
    void deactivatingSomeoneSignsThemOutAtOnce() throws Exception {
        MockHttpSession alex = signIn(ALEX, DEMO_PASSWORD);
        mvc.perform(get("/api/projects").session(alex)).andExpect(status().isOk());

        MockHttpSession daniel = signIn("daniel.okafor@devflow.example", DEMO_PASSWORD);
        mvc.perform(patch("/api/admin/users/u-1").session(daniel).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"active\": false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        mvc.perform(get("/api/projects").session(alex)).andExpect(status().isUnauthorized());
    }

    @Test
    void aRoleChangeAppliesToTheOpenSessionAtOnce() throws Exception {
        MockHttpSession alex = signIn(ALEX, DEMO_PASSWORD);
        jdbc.update("update users set role = 'viewer' where id = 'u-1'");
        mvc.perform(get("/api/auth/session").session(alex))
                .andExpect(jsonPath("$.user.role").value("viewer"))
                .andExpect(jsonPath("$.permissions").isEmpty());
        mvc.perform(post("/api/projects/p-web/tasks").session(alex).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Viewer task\", \"type\": \"task\", \"status\": \"todo\", \"priority\": \"low\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(AccessPolicy.VIEWER_MESSAGE));
    }

    @Test
    void changingYourPasswordKeepsThisSessionAndSignsOutTheOthers() throws Exception {
        MockHttpSession laptop = signIn(ALEX, DEMO_PASSWORD);
        MockHttpSession phone = signIn(ALEX, DEMO_PASSWORD);

        changePassword(laptop, "wrong-current-1", "a-brand-new-passphrase")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.currentPassword").value("That isn't your current password."));
        changePassword(laptop, DEMO_PASSWORD, "short")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.newPassword").value("Use at least 10 characters."));
        changePassword(laptop, DEMO_PASSWORD, ALEX)
                .andExpect(jsonPath("$.errors.newPassword").value("Don't use your email address as your password."));

        changePassword(laptop, DEMO_PASSWORD, "a-brand-new-passphrase").andExpect(status().isNoContent());

        mvc.perform(get("/api/projects").session(laptop)).andExpect(status().isOk());
        mvc.perform(get("/api/projects").session(phone)).andExpect(status().isUnauthorized());
        attempt(ALEX, DEMO_PASSWORD).andExpect(status().isUnauthorized());
        attempt(ALEX, "a-brand-new-passphrase").andExpect(status().isOk());
    }

    private ResultActions attempt(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(login(email, password)));
    }

    private ResultActions changePassword(MockHttpSession session, String current, String next) throws Exception {
        return mvc.perform(put("/api/auth/password").session(session).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\": \"" + current + "\", \"newPassword\": \"" + next + "\"}"));
    }

    private static String login(String email, String password) {
        return "{\"email\": \"" + email + "\", \"password\": \"" + password + "\"}";
    }
}
