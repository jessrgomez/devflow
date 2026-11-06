package com.devflow.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devflow.common.FieldErrors;
import com.devflow.common.TimeSource;
import com.devflow.common.TooManyRequestsException;
import com.devflow.common.ValidationException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/** Roles, password rules and the sign-in throttle, without a database. */
class AuthRulesTest {

    @Test
    void rolesGrantOnlyTheirPermissionsByDefault() {
        RoleGrants grants = RoleGrants.defaults();
        assertThat(grants.workspaceValues(Role.ADMIN))
                .containsExactly("permissions.manage", "permissions.view", "projects.create", "projects.manage",
                        "projects.work_in_any", "projects.work_in_own", "settings.manage_system", "users.deactivate",
                        "users.manage", "users.remove", "users.restore", "users.view");
        assertThat(grants.has(Role.MANAGER, Permission.MANAGE_USERS)).isFalse();
        assertThat(grants.workspaceValues(Role.MANAGER))
                .containsExactly("projects.create", "projects.manage", "projects.work_in_own"); // not every project
        assertThat(grants.workspaceValues(Role.MEMBER)).containsExactly("projects.work_in_own");
        assertThat(grants.workspaceValues(Role.VIEWER)).isEmpty();
        assertThat(grants.lockedViolations()).isEmpty();
        assertThat(Role.fromValue("owner")).isEmpty();
        assertThat(Role.fromValue("viewer")).contains(Role.VIEWER);
    }

    @Test
    void passwordsNeedTenToSixtyFourCharactersAndNotTheEmail() {
        assertThat(errorFor("")).isEqualTo("Enter a password.");
        assertThat(errorFor("nine-char")).isEqualTo("Use at least 10 characters.");
        assertThat(errorFor("ten-chars!")).isNull();
        assertThat(errorFor("x".repeat(65))).isEqualTo("Use at most 64 characters.");
        // 30 emoji are 30 characters but 120 bytes: BCrypt would ignore everything after byte 72.
        assertThat(errorFor("😀".repeat(30))).isEqualTo("Use at most 64 characters.");
        assertThat(errorFor("Grace@Example.com")).isEqualTo("Don't use your email address as your password.");
    }

    @Test
    void theThrottleLocksAfterFiveFailuresUntilTheOldestIsFifteenMinutesOld() {
        MutableClock clock = new MutableClock(Instant.parse("2026-10-29T09:00:00Z"));
        LoginThrottle throttle = new LoginThrottle(new TimeSource(clock));

        for (int i = 0; i < LoginThrottle.MAX_FAILURES; i++) {
            throttle.check("login:a@b.c");
            throttle.recordFailure("login:a@b.c");
            clock.advance(Duration.ofMinutes(1));
        }
        assertThatThrownBy(() -> throttle.check("login:a@b.c"))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessage("Too many sign-in attempts. Try again in 10 minutes.");
        throttle.check("login:other@b.c");

        clock.advance(Duration.ofMinutes(10)); // the first failure is now 15 minutes old
        throttle.check("login:a@b.c");

        throttle.recordFailure("login:a@b.c");
        throttle.reset("login:a@b.c");
        throttle.check("login:a@b.c");
    }

    private static String errorFor(String password) {
        FieldErrors errors = new FieldErrors();
        PasswordRules.check(errors, "password", password, "grace@example.com");
        try {
            errors.throwIfAny();
            return null;
        } catch (ValidationException ex) {
            return ex.errors().get("password");
        }
    }

    private static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
