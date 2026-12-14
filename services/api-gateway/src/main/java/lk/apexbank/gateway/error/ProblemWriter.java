package lk.apexbank.gateway.error;

import java.net.URI;
import lk.apexbank.gateway.filter.CorrelationIdFilter;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/** Writes every gateway error as an RFC 9457 Problem Details body. */
public final class ProblemWriter {

    private static final JsonMapper MAPPER = JsonMapper.builder()
            .addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class)
            .build();

    private ProblemWriter() {
    }

    public static Mono<Void> write(ServerWebExchange exchange, ErrorCode errorCode, String detail) {
        ServerHttpResponse response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.empty();
        }
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(errorCode.status(), detail);
        problem.setProperty("errorCode", errorCode.name());
        problem.setProperty("correlationId", CorrelationIdFilter.id(exchange));
        instance(exchange).ifPresent(problem::setInstance);
        response.setStatusCode(errorCode.status());
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        byte[] body = MAPPER.writeValueAsBytes(problem);
        response.getHeaders().setContentLength(body.length);
        return response.writeWith(Mono.fromSupplier(() -> response.bufferFactory().wrap(body)));
    }

    private static java.util.Optional<URI> instance(ServerWebExchange exchange) {
        try {
            return java.util.Optional.of(URI.create(exchange.getRequest().getURI().getRawPath()));
        } catch (IllegalArgumentException ex) {
            return java.util.Optional.empty();
        }
    }
}
