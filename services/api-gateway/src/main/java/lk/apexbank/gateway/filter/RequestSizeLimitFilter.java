package lk.apexbank.gateway.filter;

import lk.apexbank.gateway.config.GatewayProperties;
import lk.apexbank.gateway.error.ErrorCode;
import lk.apexbank.gateway.error.ProblemWriter;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Refuses bodies above the limit. A declared length is checked at once; a chunked body is read up to the
 * limit first, so that nothing oversized reaches a service.
 */
@Component
@Order(-98) // after authentication and rate limiting, so refused callers are never buffered
public class RequestSizeLimitFilter implements WebFilter {

    private final int maxBytes;

    public RequestSizeLimitFilter(GatewayProperties properties) {
        this.maxBytes = Math.toIntExact(properties.maxRequestSize().toBytes());
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        long length = request.getHeaders().getContentLength();
        if (length > maxBytes) {
            return tooLarge(exchange);
        }
        if (length >= 0 || !request.getHeaders().containsHeader(HttpHeaders.TRANSFER_ENCODING)) {
            return chain.filter(exchange);
        }
        return DataBufferUtils.join(request.getBody(), maxBytes)
                .map(buffer -> {
                    byte[] bytes = new byte[buffer.readableByteCount()];
                    buffer.read(bytes);
                    DataBufferUtils.release(buffer);
                    return bytes;
                })
                .defaultIfEmpty(new byte[0])
                .flatMap(bytes -> chain.filter(exchange.mutate().request(cached(exchange, bytes)).build()));
    }

    private static ServerHttpRequest cached(ServerWebExchange exchange, byte[] bytes) {
        return new ServerHttpRequestDecorator(exchange.getRequest()) {
            @Override
            public Flux<DataBuffer> getBody() {
                return Flux.defer(() -> Flux.just(exchange.getResponse().bufferFactory().wrap(bytes)));
            }
        };
    }

    private static Mono<Void> tooLarge(ServerWebExchange exchange) {
        return ProblemWriter.write(exchange, ErrorCode.PAYLOAD_TOO_LARGE, "Request body is too large");
    }
}
