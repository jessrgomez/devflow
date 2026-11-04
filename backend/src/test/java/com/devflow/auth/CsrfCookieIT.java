package com.devflow.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Signing in exactly like the browser does: read the XSRF-TOKEN cookie, send
 * it back in the X-XSRF-TOKEN header.
 *
 * Runs in its own application context: the csrf() helper the other tests use
 * swaps the shared CSRF store for a test one for the rest of the run, after
 * which no cookie would be issued. (MockMvc also drops the SameSite attribute
 * when it formats cookies; the real server sends SameSite=Lax.)
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class CsrfCookieIT extends ApiIntegrationTest {

    @Test
    void signsInWithTheRealCsrfCookieAndGetsTheRolesPermissions() throws Exception {
        MvcResult anonymous = mvc.perform(get("/api/auth/session"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false))
                .andExpect(jsonPath("$.user").doesNotExist())
                .andReturn();
        String setCookie = xsrfSetCookie(anonymous);
        assertThat(setCookie).as("the CSRF cookie is set for the frontend to read").isNotNull()
                .doesNotContain("HttpOnly");
        Cookie xsrf = cookieFrom(setCookie);

        // Without the header copied from the cookie, the request is refused.
        mvc.perform(post("/api/auth/login").cookie(xsrf).contentType(MediaType.APPLICATION_JSON)
                        .content(login("alex.rivera@devflow.example")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(ProblemResponses.CSRF_MESSAGE));

        MvcResult signedIn = mvc.perform(post("/api/auth/login").cookie(xsrf).header("X-XSRF-TOKEN", xsrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON).content(login(" Alex.Rivera@DevFlow.example ")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.user.id").value("u-1"))
                .andExpect(jsonPath("$.user.role").value("member"))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.permissions", contains("projects.work_in_own")))
                .andReturn();
        String rotated = xsrfSetCookie(signedIn);
        assertThat(rotated).as("signing in issues a new CSRF token").isNotNull();
        Cookie newXsrf = cookieFrom(rotated);
        assertThat(newXsrf.getValue()).isNotEqualTo(xsrf.getValue());

        MockHttpSession session = (MockHttpSession) signedIn.getRequest().getSession(false);
        mvc.perform(get("/api/auth/session").session(session))
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.user.name").value("Alex Rivera"));

        // The old token no longer works for changes; the new one does.
        mvc.perform(post("/api/auth/logout").session(session).cookie(newXsrf).header("X-XSRF-TOKEN", xsrf.getValue()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/logout").session(session).cookie(newXsrf).header("X-XSRF-TOKEN", newXsrf.getValue()))
                .andExpect(status().isNoContent());
    }

    /** The XSRF-TOKEN Set-Cookie header with a value (a removal has an empty one), as the browser receives it. */
    private static String xsrfSetCookie(MvcResult result) {
        return result.getResponse().getHeaders("Set-Cookie").stream()
                .filter(value -> value.startsWith("XSRF-TOKEN=") && !value.startsWith("XSRF-TOKEN=;"))
                .reduce((first, second) -> second)
                .orElse(null);
    }

    private static Cookie cookieFrom(String setCookie) {
        String pair = setCookie.split(";", 2)[0];
        return new Cookie("XSRF-TOKEN", pair.substring("XSRF-TOKEN=".length()));
    }

    private static String login(String email) {
        return "{\"email\": \"" + email + "\", \"password\": \"" + DEMO_PASSWORD + "\"}";
    }
}
