package lk.apexbank.loan.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import lk.apexbank.loan.config.LoanProperties;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

class ResilientCallTest {

    private final ResilientCall resilience = new ResilientCall("test", new LoanProperties.Calls(
            Duration.ofSeconds(2), Duration.ofSeconds(3), 3, Duration.ofMillis(1), Duration.ofMillis(100),
            20, 10, 50, Duration.ofSeconds(10)));

    @Test
    void triesAQuickFailureThreeTimes() {
        assertThat(attempts(Duration.ZERO)).isEqualTo(3);
    }

    @Test
    void doesNotRepeatAnAttemptThatUsedUpTheTime() {
        assertThat(attempts(Duration.ofMillis(150))).isEqualTo(1);
    }

    private int attempts(Duration each) {
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> resilience.execute(() -> {
            calls.incrementAndGet();
            try {
                Thread.sleep(each);
            } catch (InterruptedException ex) {
                throw new IllegalStateException(ex);
            }
            throw new ResourceAccessException("down");
        })).isInstanceOf(ResourceAccessException.class);
        return calls.get();
    }
}
