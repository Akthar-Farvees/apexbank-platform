package lk.apexbank.gateway.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.TimeMeter;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class TokenBucketsTest {

    private static final long SECOND = 1_000_000_000L;

    private final AtomicLong now = new AtomicLong();
    private final TimeMeter time = new TimeMeter() {
        @Override
        public long currentTimeNanos() {
            return now.get();
        }

        @Override
        public boolean isWallClockBased() {
            return false;
        }
    };
    private final TokenBuckets logins = new TokenBuckets(
            Bandwidth.builder().capacity(5).refillIntervally(5, Duration.ofMinutes(1)).build(),
            Duration.ofMinutes(1), time);

    @Test
    void allowsFivePerMinuteAndSaysHowLongToWait() {
        for (int i = 0; i < 5; i++) {
            assertThat(logins.tryConsume("ip")).isZero();
        }
        now.set(20 * SECOND);
        assertThat(logins.tryConsume("ip")).isEqualTo(40 * SECOND);

        now.set(60 * SECOND);
        assertThat(logins.tryConsume("ip")).isZero();
    }

    @Test
    void dropsIdleBuckets() {
        logins.tryConsume("a");
        logins.tryConsume("b");
        now.set(61 * SECOND);

        logins.tryConsume("c");

        assertThat(logins.size()).isEqualTo(1);
    }
}
