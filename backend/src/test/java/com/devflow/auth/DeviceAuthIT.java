package com.devflow.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Signing in from the Android app (DeviceSessions): tokens instead of a cookie, rotation, expiry,
 * and every way a phone gets signed out. Requests are built by hand, without the MockMvc session
 * and CSRF helpers, the way the app sends them.
 */
class DeviceAuthIT extends ApiIntegrationTest {

    private static final String ALEX = "alex.rivera@devflow.example"; // u-1, member
    private static final String PRIYA = "priya.natarajan@devflow.example"; // u-2, member
    private static final String NEW_TASK = """
            {"title": "From the phone", "description": "", "type": "task", "status": "todo",
             "priority": "low", "assigneeId": null, "dueDate": null, "storyPoints": null}""";

    @Autowired
    private LoginThrottle throttle;

    @Autowired
    private JsonMapper json;

    /** Tokens as the app keeps them. */
    private record Phone(String access, String refresh) {
    }

    @BeforeEach
    void forgetFailedAttempts() {
        throttle.clear();
    }

    private ResultActions deviceLogin(String email, String password, String deviceName) throws Exception {
        String name = deviceName == null ? "null" : "\"" + deviceName + "\"";
        return mvc.perform(post("/api/auth/device/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\": \"" + email + "\", \"password\": \"" + password + "\", \"deviceName\": " + name + "}"));
    }

    private Phone signInPhone(String email) throws Exception {
        return tokens(deviceLogin(email, DEMO_PASSWORD, "Pixel 8").andExpect(status().isOk()).andReturn());
    }

    private Phone tokens(MvcResult result) throws Exception {
        JsonNode body = json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        return new Phone(body.get("accessToken").asString(), body.get("refreshToken").asString());
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return mvc.perform(post("/api/auth/device/refresh").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\": \"" + refreshToken + "\"}"));
    }

    private ResultActions apiGet(String path, String accessToken) throws Exception {
        return mvc.perform(get(path).header("Authorization", "Bearer " + accessToken));
    }

    private String revokedReason(String userId) {
        return jdbc.queryForObject("select revoked_reason from device_sessions where user_id = ? order by created_at desc"
                + " limit 1", String.class, userId);
    }

    @Test
    void signingInGivesTokensThatWorkLikeASessionWithoutAnyCookie() throws Exception {
        MvcResult login = deviceLogin(ALEX, DEMO_PASSWORD, "  Pixel 8  ")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value(org.hamcrest.Matchers.startsWith("dfa_")))
                .andExpect(jsonPath("$.refreshToken").value(org.hamcrest.Matchers.startsWith("dfr_")))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.session.authenticated").value(true))
                .andExpect(jsonPath("$.session.user.id").value("u-1"))
                .andExpect(jsonPath("$.session.permissions").isArray())
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andReturn();
        assertThat(login.getRequest().getSession(false)).as("no browser session").isNull();
        Phone phone = tokens(login);
        assertThat(jdbc.queryForObject("select device_name from device_sessions where user_id = 'u-1'", String.class))
                .isEqualTo("Pixel 8");

        apiGet("/api/auth/session", phone.access())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.user.id").value("u-1"));
        MvcResult projects = apiGet("/api/projects", phone.access()).andExpect(status().isOk()).andReturn();
        assertThat(projects.getRequest().getSession(false)).isNull();

        // Changes need no CSRF token with a Bearer token; the same RBAC applies as in a browser.
        mvc.perform(post("/api/projects/p-web/tasks").header("Authorization", "Bearer " + phone.access())
                        .contentType(MediaType.APPLICATION_JSON).content(NEW_TASK))
                .andExpect(status().isCreated());
        Phone viewer = signInPhone("hana.kim@devflow.example");
        mvc.perform(post("/api/projects/p-web/tasks").header("Authorization", "Bearer " + viewer.access())
                        .contentType(MediaType.APPLICATION_JSON).content(NEW_TASK))
                .andExpect(status().isForbidden());

        deviceLogin(PRIYA, DEMO_PASSWORD, null).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select device_name from device_sessions where user_id = 'u-2'", String.class))
                .isEqualTo(DeviceSessions.DEFAULT_DEVICE_NAME);
    }

    @Test
    void wrongPasswordsGetTheSameAnswerAndCountTowardsTheSameLimit() throws Exception {
        deviceLogin(ALEX, "not-the-password", null).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(AuthService.WRONG_CREDENTIALS));
        deviceLogin("nobody@devflow.example", DEMO_PASSWORD, null).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(AuthService.WRONG_CREDENTIALS));
        for (int i = 1; i < LoginThrottle.MAX_FAILURES; i++) {
            deviceLogin(ALEX, "not-the-password", null).andExpect(status().isUnauthorized());
        }
        deviceLogin(ALEX, DEMO_PASSWORD, null).andExpect(status().isTooManyRequests());
        assertThat(count("select count(*) from device_sessions")).isZero();
    }

    @Test
    void onlyHashesOfTheTokensAreStored() throws Exception {
        Phone phone = signInPhone(ALEX);
        assertThat(count("select count(*) from device_sessions where access_token_hash = ? and refresh_token_hash = ?",
                DeviceSessions.hash(phone.access()), DeviceSessions.hash(phone.refresh()))).isEqualTo(1);
        assertThat(count("select count(*) from device_sessions where access_token_hash in (?, ?)"
                + " or refresh_token_hash in (?, ?)", phone.access(), phone.refresh(), phone.access(), phone.refresh()))
                .isZero();
    }

    @Test
    void aTokenThatDoesntWorkIsRefusedEvenWithACookieSessionAlongside() throws Exception {
        MockHttpSession browser = signIn(ALEX, DEMO_PASSWORD);
        mvc.perform(get("/api/projects").session(browser)).andExpect(status().isOk());
        mvc.perform(get("/api/projects").session(browser).header("Authorization", "Bearer dfa_not-a-real-token"))
                .andExpect(status().isUnauthorized());
        // A Bearer header skips CSRF, so a made-up one must not let a cookie session change anything.
        mvc.perform(post("/api/projects/p-web/tasks").session(browser).header("Authorization", "Bearer x")
                        .contentType(MediaType.APPLICATION_JSON).content(NEW_TASK))
                .andExpect(status().isUnauthorized());
        // Nor sign that cookie session out (sign-out runs before the API's own checks).
        mvc.perform(post("/api/auth/logout").session(browser).header("Authorization", "Bearer dfa_made-up"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/projects").session(browser)).andExpect(status().isOk());
        // Without one, browsers still need the CSRF token.
        mvc.perform(post("/api/projects/p-web/tasks").session(browser)
                        .contentType(MediaType.APPLICATION_JSON).content(NEW_TASK))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("csrf_failed"));
        assertThat(count("select count(*) from tasks where title = 'From the phone'")).isZero();
        // A refresh token isn't an access token.
        Phone phone = signInPhone(ALEX);
        apiGet("/api/projects", phone.refresh()).andExpect(status().isUnauthorized());
    }

    @Test
    void refreshingReplacesBothTokens() throws Exception {
        Phone first = signInPhone(ALEX);
        Phone second = tokens(refresh(first.refresh()).andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresIn").value(900)).andReturn());
        assertThat(second.access()).isNotEqualTo(first.access());
        assertThat(second.refresh()).isNotEqualTo(first.refresh());

        apiGet("/api/projects", first.access()).andExpect(status().isUnauthorized());
        apiGet("/api/projects", second.access()).andExpect(status().isOk());
        refresh(second.refresh()).andExpect(status().isOk());
        refresh("dfr_" + "x".repeat(43)).andExpect(status().isUnauthorized());
        refresh("garbage").andExpect(status().isUnauthorized());
    }

    @Test
    void aReplacedRefreshTokenSentAgainRightAwayIsARetryButLaterSignsThePhoneOut() throws Exception {
        Phone first = signInPhone(ALEX);
        Phone second = tokens(refresh(first.refresh()).andExpect(status().isOk()).andReturn());

        // The phone never got that answer and asks again: new tokens, still signed in.
        Phone retried = tokens(refresh(first.refresh()).andExpect(status().isOk()).andReturn());
        apiGet("/api/projects", retried.access()).andExpect(status().isOk());
        apiGet("/api/projects", second.access()).andExpect(status().isUnauthorized());

        // Long after it was replaced, the old token can only be a copy: the phone is signed out.
        jdbc.update("update device_sessions set refreshed_at = refreshed_at - interval 2 minute");
        refresh(first.refresh()).andExpect(status().isUnauthorized());
        assertThat(revokedReason("u-1")).isEqualTo(DeviceSessions.REFRESH_REUSED);
        apiGet("/api/projects", retried.access()).andExpect(status().isUnauthorized());
        refresh(retried.refresh()).andExpect(status().isUnauthorized());
    }

    @Test
    void anyEarlierRefreshTokenUsedAgainSignsThePhoneOut() throws Exception {
        Phone first = signInPhone(ALEX);
        Phone second = tokens(refresh(first.refresh()).andExpect(status().isOk()).andReturn());
        Phone third = tokens(refresh(second.refresh()).andExpect(status().isOk()).andReturn());
        // A copy of the first token, two replacements ago: no longer "the one just replaced".
        refresh(first.refresh()).andExpect(status().isUnauthorized());
        assertThat(revokedReason("u-1")).isEqualTo(DeviceSessions.REFRESH_REUSED);
        apiGet("/api/projects", third.access()).andExpect(status().isUnauthorized());
        refresh(third.refresh()).andExpect(status().isUnauthorized());
    }

    @Test
    void aCopyUsedRightAfterTheRealPhoneRefreshedIsCaughtWhenThePhoneComesBack() throws Exception {
        Phone first = signInPhone(ALEX);
        Phone phone = tokens(refresh(first.refresh()).andExpect(status().isOk()).andReturn());
        // Someone with a copy of the first token, within the retry window: looks like a retry, gets tokens.
        Phone copy = tokens(refresh(first.refresh()).andExpect(status().isOk()).andReturn());
        // The real phone's token was replaced by that: using it signs the phone (and the copy) out.
        refresh(phone.refresh()).andExpect(status().isUnauthorized());
        assertThat(revokedReason("u-1")).isEqualTo(DeviceSessions.REFRESH_REUSED);
        apiGet("/api/projects", copy.access()).andExpect(status().isUnauthorized());
        refresh(copy.refresh()).andExpect(status().isUnauthorized());
    }

    @Test
    void atMostTenPhonesStaySignedInTheOldestGoes() throws Exception {
        Phone oldest = signInPhone(ALEX);
        jdbc.update("update device_sessions set created_at = created_at - interval 1 minute");
        for (int i = 1; i < DeviceSessions.MAX_PHONES; i++) {
            signInPhone(ALEX);
        }
        apiGet("/api/projects", oldest.access()).andExpect(status().isOk());
        Phone newest = signInPhone(ALEX);
        apiGet("/api/projects", oldest.access()).andExpect(status().isUnauthorized());
        apiGet("/api/projects", newest.access()).andExpect(status().isOk());
        assertThat(count("select count(*) from device_sessions where user_id = 'u-1' and revoked_at is null"))
                .isEqualTo(DeviceSessions.MAX_PHONES);
        assertThat(count("select count(*) from device_sessions where revoked_reason = ?", DeviceSessions.TOO_MANY_PHONES))
                .isEqualTo(1);
    }

    @Test
    void tokensRunOut() throws Exception {
        Phone phone = signInPhone(ALEX);
        jdbc.update("update device_sessions set access_expires_at = utc_timestamp(3) - interval 1 second");
        apiGet("/api/projects", phone.access()).andExpect(status().isUnauthorized());
        Phone renewed = tokens(refresh(phone.refresh()).andExpect(status().isOk()).andReturn());

        // 7 days without new tokens.
        jdbc.update("update device_sessions set refreshed_at = utc_timestamp(3) - interval 7 day - interval 1 second");
        refresh(renewed.refresh()).andExpect(status().isUnauthorized());
        assertThat(revokedReason("u-1")).isEqualTo(DeviceSessions.EXPIRED);

        // 30 days after signing in, however often it was used.
        Phone again = signInPhone(ALEX);
        jdbc.update("update device_sessions set expires_at = utc_timestamp(3) - interval 1 second where revoked_at is null");
        refresh(again.refresh()).andExpect(status().isUnauthorized());
    }

    @Test
    void signingOutEndsBothTokens() throws Exception {
        Phone phone = signInPhone(ALEX);
        Phone other = signInPhone(ALEX);
        String body = "{\"refreshToken\": \"" + phone.refresh() + "\"}";
        mvc.perform(post("/api/auth/device/logout").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNoContent());
        apiGet("/api/projects", phone.access()).andExpect(status().isUnauthorized());
        refresh(phone.refresh()).andExpect(status().isUnauthorized());
        apiGet("/api/projects", other.access()).andExpect(status().isOk());
        // Again, or with nonsense: still fine.
        mvc.perform(post("/api/auth/device/logout").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/auth/device/logout").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\": \"nonsense\"}")).andExpect(status().isNoContent());
        // An access token that stopped working, sent along, doesn't keep a phone from signing out.
        Phone stale = signInPhone(ALEX);
        jdbc.update("update device_sessions set access_expires_at = utc_timestamp(3) - interval 1 second");
        mvc.perform(post("/api/auth/device/logout").header("Authorization", "Bearer " + stale.access())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"refreshToken\": \"" + stale.refresh() + "\"}"))
                .andExpect(status().isNoContent());
        refresh(stale.refresh()).andExpect(status().isUnauthorized());
    }

    @Test
    void changingThePasswordOnAPhoneKeepsThatPhoneAndSignsOutTheOthers() throws Exception {
        Phone phone = signInPhone(ALEX);
        Phone otherPhone = signInPhone(ALEX);
        MockHttpSession browser = signIn(ALEX, DEMO_PASSWORD);

        MvcResult changed = mvc.perform(put("/api/auth/password").header("Authorization", "Bearer " + phone.access())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\": \"" + DEMO_PASSWORD + "\", \"newPassword\": \"a-brand-new-passphrase\"}"))
                .andExpect(status().isNoContent())
                .andReturn();
        assertThat(changed.getRequest().getSession(false)).as("no browser session started").isNull();

        apiGet("/api/projects", phone.access()).andExpect(status().isOk());
        refresh(phone.refresh()).andExpect(status().isOk());
        apiGet("/api/projects", otherPhone.access()).andExpect(status().isUnauthorized());
        refresh(otherPhone.refresh()).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/projects").session(browser)).andExpect(status().isUnauthorized());
        assertThat(count("select count(*) from device_sessions where revoked_reason = ?", DeviceSessions.PASSWORD_CHANGED))
                .isEqualTo(1);
    }

    @Test
    void changingThePasswordInABrowserSignsOutEveryPhone() throws Exception {
        Phone phone = signInPhone(ALEX);
        MockHttpSession browser = signIn(ALEX, DEMO_PASSWORD);
        mvc.perform(put("/api/auth/password").session(browser).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\": \"" + DEMO_PASSWORD + "\", \"newPassword\": \"a-brand-new-passphrase\"}"))
                .andExpect(status().isNoContent());
        apiGet("/api/projects", phone.access()).andExpect(status().isUnauthorized());
        refresh(phone.refresh()).andExpect(status().isUnauthorized());
        assertThat(revokedReason("u-1")).isEqualTo(DeviceSessions.PASSWORD_CHANGED);
    }

    @Test
    void deactivatingAnAccountOrResettingItsPasswordSignsOutItsPhones() throws Exception {
        Phone alex = signInPhone(ALEX);
        Phone priya = signInPhone(PRIYA);
        actAs(ADMIN);

        patchJson("/api/admin/users/u-1", "{\"active\": false}").andExpect(status().isOk());
        apiGet("/api/projects", alex.access()).andExpect(status().isUnauthorized());
        refresh(alex.refresh()).andExpect(status().isUnauthorized());
        assertThat(revokedReason("u-1")).isEqualTo(DeviceSessions.DEACTIVATED);
        // Reactivated: the phone still has to sign in again.
        patchJson("/api/admin/users/u-1", "{\"active\": true}").andExpect(status().isOk());
        refresh(alex.refresh()).andExpect(status().isUnauthorized());

        putJson("/api/admin/users/u-2/password", "{\"password\": \"a-temporary-passphrase\"}")
                .andExpect(status().isNoContent());
        apiGet("/api/projects", priya.access()).andExpect(status().isUnauthorized());
        refresh(priya.refresh()).andExpect(status().isUnauthorized());
        assertThat(revokedReason("u-2")).isEqualTo(DeviceSessions.PASSWORD_RESET);
    }

    @Test
    void anAccountThatCantSignInAnyMoreGetsNoNewTokensEvenIfNothingRevokedThem() throws Exception {
        Phone phone = signInPhone(ALEX);
        // Changed directly in the database: no revocation ran, the account check still catches it.
        jdbc.update("update users set active = false where id = 'u-1'");
        apiGet("/api/projects", phone.access()).andExpect(status().isUnauthorized());
        refresh(phone.refresh()).andExpect(status().isUnauthorized());
        assertThat(revokedReason("u-1")).isEqualTo(DeviceSessions.ACCOUNT_UNUSABLE);
    }

    @Test
    void signingOutTheOtherPhones() throws Exception {
        Phone phone = signInPhone(ALEX);
        Phone otherPhone = signInPhone(ALEX);
        Phone priya = signInPhone(PRIYA);

        mvc.perform(post("/api/auth/device/sign-out-others").header("Authorization", "Bearer " + phone.access()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.signedOut").value(1));
        apiGet("/api/projects", phone.access()).andExpect(status().isOk());
        apiGet("/api/projects", otherPhone.access()).andExpect(status().isUnauthorized());
        apiGet("/api/projects", priya.access()).andExpect(status().isOk());

        // From a browser: every phone; with the CSRF token, like any change.
        MockHttpSession browser = signIn(ALEX, DEMO_PASSWORD);
        mvc.perform(post("/api/auth/device/sign-out-others").session(browser)).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/device/sign-out-others").session(browser).with(csrf()))
                .andExpect(jsonPath("$.signedOut").value(1));
        apiGet("/api/projects", phone.access()).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/device/sign-out-others").with(csrf())).andExpect(status().isUnauthorized());
    }

    @Test
    void liveTicketsAreForTheAppOnly() throws Exception {
        Phone phone = signInPhone(ALEX);
        mvc.perform(post("/api/auth/device/live-ticket").header("Authorization", "Bearer " + phone.access()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticket").isString())
                .andExpect(jsonPath("$.expiresIn").value(30));
        MockHttpSession browser = signIn(ALEX, DEMO_PASSWORD);
        mvc.perform(post("/api/auth/device/live-ticket").session(browser).with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    void theAppsPagesMayCallTheApiWithTokensButNotWithCookies() throws Exception {
        mvc.perform(options("/api/tasks/t-142")
                        .header("Origin", "https://localhost")
                        .header("Access-Control-Request-Method", "PATCH")
                        .header("Access-Control-Request-Headers", "authorization,content-type,idempotency-key,if-match"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://localhost"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
        mvc.perform(options("/api/auth/device/login")
                        .header("Origin", "https://localhost")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type"))
                .andExpect(status().isOk());
        // Browser origins keep their cookie access, and others get none.
        mvc.perform(options("/api/tasks/t-142")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "PATCH"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
        mvc.perform(options("/api/auth/device/login")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }
}
