package com.devflow.auth;

import com.devflow.common.DevflowProperties;
import com.devflow.user.UserRepository;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.ContentSecurityPolicyHeaderWriter;
import org.springframework.security.web.header.writers.DelegatingRequestMatcherHeaderWriter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;

/**
 * How the API is protected:
 *
 * - Sign-in creates a server-side session. The browser only holds the session
 *   cookie (HttpOnly, so scripts can't read it; SameSite=Lax).
 * - Every change (POST/PUT/PATCH/DELETE) also needs the CSRF token: the
 *   XSRF-TOKEN cookie, echoed back in the X-XSRF-TOKEN header. Other sites
 *   can't read the cookie, so they can't forge requests with the session.
 * - Everything under /api needs a signed-in session, except checking the
 *   session, signing in and the health check. What each role may do is checked
 *   in the services (AccessPolicy), next to the rest of the business rules.
 * - /api/integrations/** is called by GitHub and CI, not browsers: no session
 *   and no CSRF token, but a signature or token checked by each endpoint.
 * - The app's own pages (when the API serves the built frontend) get a strict
 *   Content-Security-Policy: scripts, styles and connections from this origin only.
 * - The Android app signs in with tokens instead of a cookie (DeviceSessions):
 *   "Authorization: Bearer" on every request (DeviceTokenFilter). Those requests
 *   need no CSRF token: a browser never adds that header by itself, so another
 *   site can't make one. A Bearer token that doesn't work is a 401, never a
 *   fallback to a cookie sent along.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    static final String APP_CSP = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
            + "img-src 'self' data: blob:; font-src 'self'; connect-src 'self'; object-src 'none'; "
            + "base-uri 'self'; form-action 'self'; frame-ancestors 'none'";

    @Bean
    PasswordEncoder passwordEncoder() {
        // BCrypt today; the "{bcrypt}" prefix lets the algorithm change later without breaking stored hashes.
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    CookieCsrfTokenRepository csrfTokenRepository(DevflowProperties properties) {
        // Readable by the frontend's JavaScript on purpose: it copies the value into the X-XSRF-TOKEN header.
        CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repository.setCookieCustomizer(cookie -> cookie.sameSite("Lax").secure(properties.secureCookies()));
        return repository;
    }

    /** On sign-in: a new session ID (no session fixation) and a new CSRF token. */
    @Bean
    SessionAuthenticationStrategy sessionAuthenticationStrategy(CookieCsrfTokenRepository csrfTokenRepository) {
        CsrfAuthenticationStrategy newCsrfToken = new CsrfAuthenticationStrategy(csrfTokenRepository);
        newCsrfToken.setRequestHandler(new CsrfTokenRequestAttributeHandler());
        return new CompositeSessionAuthenticationStrategy(List.of(new ChangeSessionIdAuthenticationStrategy(),
                newCsrfToken));
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityContextRepository securityContextRepository,
            CookieCsrfTokenRepository csrfTokenRepository, UserRepository users, DeviceSessions deviceSessions,
            LiveTickets liveTickets) throws Exception {
        // Plain (not masked) tokens: the frontend sends back exactly the cookie's value. The cookie is
        // first issued by GET /api/auth/session, which the frontend calls when it starts (AuthController).
        http
                .securityContext(context -> context.securityContextRepository(securityContextRepository))
                .csrf(csrf -> csrf.csrfTokenRepository(csrfTokenRepository)
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                        .ignoringRequestMatchers("/api/integrations/**")
                        .ignoringRequestMatchers(DeviceTokenFilter::signedInWithToken)
                        .ignoringRequestMatchers("/api/auth/device/login", "/api/auth/device/refresh",
                                "/api/auth/device/logout"))
                .cors(Customizer.withDefaults())
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/api/auth/session").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/device/login", "/api/auth/device/refresh",
                                "/api/auth/device/logout").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/health").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/integrations/**").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().permitAll())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(ProblemResponses::unauthorized)
                        .accessDeniedHandler(ProblemResponses::forbidden))
                .headers(headers -> headers.addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(
                        new NegatedRequestMatcher(PathPatternRequestMatcher.pathPattern("/api/**")),
                        new ContentSecurityPolicyHeaderWriter(APP_CSP))))
                .logout(logout -> logout
                        .logoutUrl("/api/auth/logout")
                        .deleteCookies("JSESSIONID")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
                // The app's token is checked before CSRF and sign-out (so only a working token skips CSRF); the
                // account behind any sign-in is checked just before authorization.
                .addFilterBefore(new DeviceTokenFilter(deviceSessions, liveTickets), CsrfFilter.class)
                .addFilterBefore(new ActiveAccountFilter(users), AuthorizationFilter.class);
        return http.build();
    }
}
