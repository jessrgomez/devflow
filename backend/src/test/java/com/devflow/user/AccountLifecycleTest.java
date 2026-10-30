package com.devflow.user;

import static org.assertj.core.api.Assertions.assertThat;

import com.devflow.auth.Role;
import com.devflow.common.Like;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** The 30-day removal rule at its exact boundaries (no database, fixed times). */
class AccountLifecycleTest {

    private static final Instant DEACTIVATED = Instant.parse("2026-09-01T10:00:00Z");

    private static User deactivatedAt(Instant when) {
        User user = new User("u-x", "Leo Park", "LP", "leo@devflow.example", "", "#0070b8", Role.MEMBER);
        user.setActive(false, when);
        return user;
    }

    @Test
    void notEligibleOneMillisecondBeforeThirtyDays() {
        Instant now = DEACTIVATED.plus(Duration.ofDays(30)).minusMillis(1);
        assertThat(AccountLifecycle.isEligibleForRemoval(deactivatedAt(DEACTIVATED), now)).isFalse();
    }

    @Test
    void notEligibleAfterTwentyNineDays() {
        Instant now = DEACTIVATED.plus(Duration.ofDays(29)).plus(Duration.ofHours(23));
        assertThat(AccountLifecycle.isEligibleForRemoval(deactivatedAt(DEACTIVATED), now)).isFalse();
    }

    @Test
    void eligibleAtExactlyThirtyDaysAndAfter() {
        User user = deactivatedAt(DEACTIVATED);
        assertThat(AccountLifecycle.removableFrom(user)).isEqualTo(Instant.parse("2026-10-01T10:00:00Z"));
        assertThat(AccountLifecycle.isEligibleForRemoval(user, DEACTIVATED.plus(Duration.ofDays(30)))).isTrue();
        assertThat(AccountLifecycle.isEligibleForRemoval(user, DEACTIVATED.plus(Duration.ofDays(400)))).isTrue();
    }

    @Test
    void reactivatingRestartsTheClock() {
        User user = deactivatedAt(DEACTIVATED);
        Instant later = DEACTIVATED.plus(Duration.ofDays(40));
        user.setActive(true, later);
        assertThat(user.getDeactivatedAt()).isNull();
        assertThat(AccountLifecycle.isEligibleForRemoval(user, later)).isFalse();

        user.setActive(false, later);
        assertThat(AccountLifecycle.isEligibleForRemoval(user, later.plus(Duration.ofDays(29)))).isFalse();
        assertThat(AccountLifecycle.isEligibleForRemoval(user, later.plus(Duration.ofDays(30)))).isTrue();
    }

    @Test
    void activeAndRemovedAccountsAreNeverEligible() {
        User active = new User("u-y", "Ana", "AN", "ana@devflow.example", "", "#0070b8", Role.MEMBER);
        assertThat(AccountLifecycle.removableFrom(active)).isNull();
        assertThat(AccountLifecycle.isEligibleForRemoval(active, DEACTIVATED.plus(Duration.ofDays(99)))).isFalse();

        User removed = deactivatedAt(DEACTIVATED);
        removed.markRemoved(DEACTIVATED.plus(Duration.ofDays(31)));
        assertThat(AccountLifecycle.isEligibleForRemoval(removed, DEACTIVATED.plus(Duration.ofDays(99)))).isFalse();
        removed.restore();
        assertThat(AccountLifecycle.isEligibleForRemoval(removed, DEACTIVATED.plus(Duration.ofDays(99))))
                .as("restored: deactivated, with its original date").isTrue();
    }

    @Test
    void searchTextIsEscapedForLike() {
        assertThat(Like.contains("  ")).isNull();
        assertThat(Like.contains("Leo")).isEqualTo("%leo%");
        assertThat(Like.contains("100%_x!")).isEqualTo("%100!%!_x!!%");
        assertThat(Like.startsWith("Web-1")).isEqualTo("web-1%");
    }
}
