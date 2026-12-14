package lk.apexbank.payment.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

class NotificationExecutorTest {

    @Test
    void dropsWorkWhenFullInsteadOfRunningItOnTheCallerOrFailing() throws InterruptedException {
        ThreadPoolTaskExecutor executor = new PaymentConfig().notificationExecutor(new PaymentProperties(
                new PaymentProperties.Transfer(BigDecimal.ONE, BigDecimal.TEN), Duration.ofSeconds(2),
                new PaymentProperties.Notifications(1, 1, Duration.ofSeconds(2))));
        executor.initialize();
        CountDownLatch release = new CountDownLatch(1);
        List<String> ran = new CopyOnWriteArrayList<>();
        MDC.put("correlationId", "c-1");
        try {
            executor.execute(() -> {
                try {
                    release.await();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                ran.add("running " + MDC.get("correlationId") + " virtual=" + Thread.currentThread().isVirtual());
            });
            executor.execute(() -> ran.add("queued"));
            executor.execute(() -> ran.add("dropped"));
            release.countDown();
            executor.getThreadPoolExecutor().shutdown();

            assertThat(executor.getThreadPoolExecutor().awaitTermination(5, TimeUnit.SECONDS)).isTrue();
            assertThat(ran).containsExactly("running c-1 virtual=true", "queued");
        } finally {
            MDC.clear();
            executor.shutdown();
        }
    }
}
