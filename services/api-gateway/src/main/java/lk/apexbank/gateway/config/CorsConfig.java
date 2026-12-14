package lk.apexbank.gateway.config;

import java.util.List;
import lk.apexbank.gateway.error.ErrorCode;
import lk.apexbank.gateway.error.ProblemWriter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsProcessor;
import org.springframework.web.cors.reactive.CorsUtils;
import org.springframework.web.cors.reactive.DefaultCorsProcessor;
import org.springframework.web.server.WebFilter;

/** CORS is denied unless an origin is listed; wildcards are refused. */
@Configuration(proxyBeanMethods = false)
public class CorsConfig {

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE + 1)
    WebFilter corsFilter(GatewayProperties properties) {
        CorsConfiguration cors = configuration(properties);
        CorsProcessor processor = new DefaultCorsProcessor();
        return (exchange, chain) -> {
            if (!CorsUtils.isCorsRequest(exchange.getRequest())) {
                return chain.filter(exchange);
            }
            // Decide first, so that a refusal can be written as Problem Details.
            String origin = exchange.getRequest().getHeaders().getOrigin();
            if (cors.checkOrigin(origin) == null) {
                return ProblemWriter.write(exchange, ErrorCode.FORBIDDEN, "Cross-origin request is not allowed");
            }
            boolean allowed = processor.process(cors, exchange);
            return allowed && !CorsUtils.isPreFlightRequest(exchange.getRequest())
                    ? chain.filter(exchange) : exchange.getResponse().setComplete();
        };
    }

    static CorsConfiguration configuration(GatewayProperties properties) {
        List<String> origins = properties.allowedOrigins().stream().filter(o -> !o.isBlank()).toList();
        if (origins.stream().anyMatch(origin -> origin.contains("*"))) {
            throw new IllegalStateException("apexbank.gateway.allowed-origins must not contain wildcards");
        }
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(origins);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Correlation-Id"));
        cors.setExposedHeaders(List.of("X-Correlation-Id", "Retry-After", "Location"));
        return cors;
    }
}
