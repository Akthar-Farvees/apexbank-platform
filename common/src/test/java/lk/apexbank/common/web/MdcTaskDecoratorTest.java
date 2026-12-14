package lk.apexbank.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class MdcTaskDecoratorTest {

    private final MdcTaskDecorator decorator = new MdcTaskDecorator();

    @AfterEach
    void clear() {
        MDC.clear();
    }

    @Test
    void carriesTheCorrelationIdToAnotherThreadAndLeavesNothingBehind() throws Exception {
        MDC.put(CorrelationId.MDC_KEY, "corr-async");
        var seen = new AtomicReference<String>();
        var leftOver = new AtomicReference<String>("unset");
        Runnable task = decorator.decorate(() -> seen.set(MDC.get(CorrelationId.MDC_KEY)));
        // The value is taken when the task is submitted, not when it runs.
        MDC.put(CorrelationId.MDC_KEY, "later-request");

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            executor.submit(task).get();
            executor.submit(() -> leftOver.set(MDC.get(CorrelationId.MDC_KEY))).get();
        }

        assertThat(seen.get()).isEqualTo("corr-async");
        assertThat(leftOver.get()).isNull();
    }

    @Test
    void givesTheRunningThreadItsOwnContextBackEvenWhenTheTaskFails() {
        Runnable task = decorator.decorate(() -> {
            throw new IllegalStateException("boom");
        });
        MDC.put(CorrelationId.MDC_KEY, "own");

        try {
            task.run();
        } catch (IllegalStateException expected) {
            // the point is what the context looks like afterwards
        }

        assertThat(MDC.get(CorrelationId.MDC_KEY)).isEqualTo("own");
    }
}
