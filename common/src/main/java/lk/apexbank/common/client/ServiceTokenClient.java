package lk.apexbank.common.client;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.locks.ReentrantLock;
import lk.apexbank.common.error.DownstreamUnavailableException;
import lk.apexbank.common.web.CorrelationId;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Obtains this service's token from identity-service and caches it until shortly before expiry. */
public class ServiceTokenClient {

    private static final String PATH = "/internal/v1/service-tokens";

    private final RestClient restClient;
    private final String clientId;
    private final String clientSecret;
    private final Duration refreshMargin;
    private final Clock clock;
    // ReentrantLock rather than synchronized, so waiting virtual threads are not pinned.
    private final ReentrantLock lock = new ReentrantLock();
    private volatile CachedToken cached;

    public ServiceTokenClient(RestClient restClient, String clientId, String clientSecret,
            Duration refreshMargin, Clock clock) {
        this.restClient = restClient;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.refreshMargin = refreshMargin;
        this.clock = clock;
    }

    /** Returns a token that stays valid for at least the refresh margin where possible. */
    public String token() {
        CachedToken current = cached;
        if (current != null && current.isFresh(clock.instant())) {
            return current.value();
        }
        lock.lock();
        try {
            if (cached == null || !cached.isFresh(clock.instant())) {
                cached = fetch();
            }
            return cached.value();
        } finally {
            lock.unlock();
        }
    }

    private CachedToken fetch() {
        Instant requestedAt = clock.instant();
        TokenResponse response;
        try {
            response = restClient.post()
                    .uri(PATH)
                    .headers(headers -> {
                        headers.setBasicAuth(clientId, clientSecret);
                        headers.set(CorrelationId.HEADER, CorrelationId.currentOrNew());
                    })
                    .retrieve()
                    .body(TokenResponse.class);
        } catch (RestClientException ex) {
            throw new DownstreamUnavailableException("Identity service is unavailable", ex);
        }
        if (response == null || response.accessToken() == null) {
            throw new DownstreamUnavailableException("Identity service returned no token", null);
        }
        return new CachedToken(response.accessToken(),
                requestedAt.plusSeconds(response.expiresIn()).minus(refreshMargin));
    }

    private record TokenResponse(String accessToken, String tokenType, long expiresIn) {
        @Override
        public String toString() {
            return "TokenResponse[redacted]";
        }
    }

    private record CachedToken(String value, Instant refreshAt) {
        boolean isFresh(Instant now) {
            return now.isBefore(refreshAt);
        }

        @Override
        public String toString() {
            return "CachedToken[redacted]";
        }
    }
}
