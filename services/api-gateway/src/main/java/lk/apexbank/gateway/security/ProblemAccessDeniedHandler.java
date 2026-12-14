package lk.apexbank.gateway.security;

import lk.apexbank.gateway.error.ErrorCode;
import lk.apexbank.gateway.error.ProblemWriter;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** 403 as Problem Details. */
public class ProblemAccessDeniedHandler implements ServerAccessDeniedHandler {

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, AccessDeniedException denied) {
        return ProblemWriter.write(exchange, ErrorCode.FORBIDDEN, "Access is denied");
    }
}
