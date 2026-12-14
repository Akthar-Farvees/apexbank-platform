package lk.apexbank.gateway.error;

import java.io.IOException;
import java.util.concurrent.TimeoutException;
import lk.apexbank.gateway.filter.CorrelationIdFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.stereotype.Component;
import org.springframework.web.ErrorResponse;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;

/**
 * Turns any error raised inside the gateway into Problem Details. Error responses that a service itself
 * returns are not exceptions and pass through unchanged.
 */
@Component
@Order(-2) // ahead of Spring Boot's default error handler
public class GatewayErrorHandler implements WebExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GatewayErrorHandler.class);
    private static final int MAX_CAUSES = 10;

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable error) {
        if (exchange.getResponse().isCommitted()) {
            return Mono.error(error);
        }
        ErrorCode code = classify(error);
        if (code.status().is5xxServerError()) {
            // Path and exception type only: messages can contain internal host names or token details.
            log.error("{} for {} correlationId={}", code, exchange.getRequest().getPath().value(),
                    CorrelationIdFilter.id(exchange), code == ErrorCode.INTERNAL_ERROR ? error : null);
        }
        return ProblemWriter.write(exchange, code, detail(code));
    }

    static ErrorCode classify(Throwable error) {
        Throwable cause = error;
        for (int depth = 0; cause != null && depth < MAX_CAUSES; depth++, cause = cause.getCause()) {
            if (cause instanceof DataBufferLimitException) {
                return ErrorCode.PAYLOAD_TOO_LARGE;
            }
            // Connection refused, unknown host, timeout, connection dropped, or JWKS unreachable.
            if (cause instanceof IOException || cause instanceof TimeoutException
                    || cause instanceof AuthenticationServiceException
                    || cause.getClass().getName().startsWith("io.netty.handler.timeout.")) {
                return ErrorCode.DOWNSTREAM_UNAVAILABLE;
            }
        }
        return error instanceof ErrorResponse response ? forStatus(response.getStatusCode())
                : ErrorCode.INTERNAL_ERROR;
    }

    private static ErrorCode forStatus(HttpStatusCode status) {
        if (status.value() == HttpStatus.NOT_FOUND.value()) {
            return ErrorCode.NOT_FOUND;
        }
        if (status.value() == HttpStatus.CONTENT_TOO_LARGE.value()) {
            return ErrorCode.PAYLOAD_TOO_LARGE;
        }
        if (status.value() == HttpStatus.SERVICE_UNAVAILABLE.value()
                || status.value() == HttpStatus.GATEWAY_TIMEOUT.value()
                || status.value() == HttpStatus.BAD_GATEWAY.value()) {
            return ErrorCode.DOWNSTREAM_UNAVAILABLE;
        }
        return status.is4xxClientError() ? ErrorCode.VALIDATION_FAILED : ErrorCode.INTERNAL_ERROR;
    }

    private static String detail(ErrorCode code) {
        return switch (code) {
            case NOT_FOUND -> "Resource not found";
            case PAYLOAD_TOO_LARGE -> "Request body is too large";
            case DOWNSTREAM_UNAVAILABLE -> "A required service is unavailable";
            case VALIDATION_FAILED -> "Invalid request";
            default -> "An unexpected error occurred";
        };
    }
}
