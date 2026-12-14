package lk.apexbank.loan.client;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.function.Supplier;
import lk.apexbank.loan.config.LoanProperties;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

/**
 * Retry around a circuit breaker for one downstream service. Only use it for calls that are safe to repeat.
 * A new attempt starts only while little time has passed: quick failures are retried, but an attempt that
 * timed out is not repeated, so the request can still be answered within the gateway's 5 s.
 * Timeouts, connection failures and 5xx count against the circuit; a 409 is retried but does not, as the
 * service is healthy. Other 4xx answers are neither retried nor counted.
 */
public class ResilientCall {

    private final String name;
    private final LoanProperties.Calls settings;
    private final CircuitBreaker breaker;

    public ResilientCall(String name, LoanProperties.Calls settings) {
        this.breaker = CircuitBreaker.of(name, CircuitBreakerConfig.custom()
                .slidingWindowSize(settings.circuitWindow())
                .minimumNumberOfCalls(settings.circuitMinimumCalls())
                .failureRateThreshold(settings.circuitFailureRate())
                .waitDurationInOpenState(settings.circuitOpenFor())
                .recordExceptions(HttpServerErrorException.class, ResourceAccessException.class)
                .build());
        this.name = name;
        this.settings = settings;
    }

    public <T> T execute(Supplier<T> call) {
        long retryUntil = System.nanoTime() + settings.retryWithin().toNanos();
        // One per call, as the deadline is the call's own. The circuit breaker is what remembers.
        Retry retry = Retry.of(name, RetryConfig.custom()
                .maxAttempts(settings.maxAttempts())
                .intervalFunction(IntervalFunction.ofExponentialBackoff(settings.initialBackoff(), 2.0))
                .retryOnException(failure -> isRetryable(failure) && System.nanoTime() < retryUntil)
                .build());
        return Retry.decorateSupplier(retry, CircuitBreaker.decorateSupplier(breaker, call)).get();
    }

    private static boolean isRetryable(Throwable failure) {
        return failure instanceof HttpServerErrorException || failure instanceof ResourceAccessException
                || failure instanceof HttpClientErrorException.Conflict;
    }

    /** Forgets past failures. */
    public void reset() {
        breaker.reset();
    }

    public CircuitBreaker.State state() {
        return breaker.getState();
    }

    static ClientHttpRequestFactory requestFactory(Duration connectTimeout,
            Duration readTimeout) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connectTimeout)
                .build());
        factory.setReadTimeout(readTimeout);
        return factory;
    }
}
