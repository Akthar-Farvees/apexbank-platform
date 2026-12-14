package lk.apexbank.gateway.ratelimit;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.TimeMeter;
import java.time.Duration;
import lk.apexbank.gateway.config.GatewayProperties;
import lk.apexbank.gateway.error.ErrorCode;
import lk.apexbank.gateway.error.ProblemWriter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Login and registration are each limited per client IP, authenticated requests per user. Limits are per
 * gateway instance.
 */
@Component
@Order(-99) // straight after Spring Security (-100), so the user is known
public class RateLimitFilter implements WebFilter {

    // Matches the decoded path, as identity-service does, so percent-encoding cannot avoid the limit.
    private final ServerWebExchangeMatcher login =
            ServerWebExchangeMatchers.pathMatchers(HttpMethod.POST, "/api/v1/auth/login");
    private final ServerWebExchangeMatcher register =
            ServerWebExchangeMatchers.pathMatchers(HttpMethod.POST, "/api/v1/auth/register");
    private final ClientIpResolver clientIps;
    private final TokenBuckets loginBuckets;
    private final TokenBuckets registerBuckets;
    private final TokenBuckets userBuckets;

    @Autowired
    public RateLimitFilter(GatewayProperties properties, ClientIpResolver clientIps) {
        this(properties, clientIps, TimeMeter.SYSTEM_NANOTIME);
    }

    RateLimitFilter(GatewayProperties properties, ClientIpResolver clientIps, TimeMeter time) {
        this.clientIps = clientIps;
        var perUser = properties.rateLimit().user();
        this.loginBuckets = perMinute(properties.rateLimit().login().perMinute(), time);
        this.registerBuckets = perMinute(properties.rateLimit().register().perMinute(), time);
        this.userBuckets = new TokenBuckets(Bandwidth.builder()
                .capacity(perUser.capacity())
                .refillGreedy(perUser.perSecond(), Duration.ofSeconds(1))
                .build(), Duration.ofSeconds(Math.max(1, perUser.capacity() / perUser.perSecond()) + 1L), time);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return login.matches(exchange).flatMap(loginMatch -> loginMatch.isMatch()
                ? limitByIp(exchange, chain, loginBuckets)
                : register.matches(exchange).flatMap(registerMatch -> registerMatch.isMatch()
                        ? limitByIp(exchange, chain, registerBuckets)
                        : limitByUser(exchange, chain)));
    }

    private Mono<Void> limitByIp(ServerWebExchange exchange, WebFilterChain chain, TokenBuckets buckets) {
        return limit(exchange, chain, buckets.tryConsume(clientIps.resolve(exchange.getRequest())));
    }

    private Mono<Void> limitByUser(ServerWebExchange exchange, WebFilterChain chain) {
        return exchange.getPrincipal()
                .filter(JwtAuthenticationToken.class::isInstance)
                .map(user -> userBuckets.tryConsume(user.getName()))
                .defaultIfEmpty(0L)
                .flatMap(wait -> limit(exchange, chain, wait));
    }

    private static TokenBuckets perMinute(int requests, TimeMeter time) {
        Duration minute = Duration.ofMinutes(1);
        return new TokenBuckets(
                Bandwidth.builder().capacity(requests).refillIntervally(requests, minute).build(), minute, time);
    }

    private static Mono<Void> limit(ServerWebExchange exchange, WebFilterChain chain, long waitNanos) {
        if (waitNanos == 0) {
            return chain.filter(exchange);
        }
        long seconds = Math.max(1, Math.ceilDiv(waitNanos, 1_000_000_000L));
        exchange.getResponse().getHeaders().set(HttpHeaders.RETRY_AFTER, Long.toString(seconds));
        return ProblemWriter.write(exchange, ErrorCode.RATE_LIMITED, "Too many requests");
    }
}
