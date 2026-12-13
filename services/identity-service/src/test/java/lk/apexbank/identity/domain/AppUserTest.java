package lk.apexbank.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class AppUserTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final Duration LOCK = Duration.ofMinutes(15);

    private final AppUser user = AppUser.register("a@example.com", "hash", "A", NOW);

    @Test
    void locksOnTheFifthAttemptForFifteenMinutes() {
        for (int i = 0; i < 5; i++) {
            assertThat(attempt(NOW)).isTrue();
        }

        assertThat(user.getLockedUntil()).isEqualTo(NOW.plus(LOCK));
        assertThat(attempt(NOW.plus(LOCK).minusSeconds(1))).isFalse();
        assertThat(user.getFailedLoginCount()).isEqualTo(5);
    }

    @Test
    void startsCountingAgainWhenTheLockExpires() {
        for (int i = 0; i < 5; i++) {
            attempt(NOW);
        }

        assertThat(attempt(NOW.plus(LOCK))).isTrue();
        assertThat(user.getFailedLoginCount()).isEqualTo(1);
        assertThat(user.getLockedUntil()).isNull();
    }

    @Test
    void successClearsTheCountAndLock() {
        for (int i = 0; i < 5; i++) {
            attempt(NOW);
        }

        user.loginSucceeded(NOW);

        assertThat(user.getFailedLoginCount()).isZero();
        assertThat(user.getLockedUntil()).isNull();
    }

    private boolean attempt(Instant at) {
        return user.beginLoginAttempt(5, LOCK, at);
    }
}
