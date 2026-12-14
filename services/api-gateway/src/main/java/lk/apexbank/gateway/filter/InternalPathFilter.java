package lk.apexbank.gateway.filter;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import lk.apexbank.gateway.error.ErrorCode;
import lk.apexbank.gateway.error.ProblemWriter;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Answers 404 to anything that could be read as an internal path, before authentication and routing.
 * No public path has an {@code internal} segment, so any such segment is refused, however it is written.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
public class InternalPathFilter implements WebFilter {

    private static final int MAX_DECODINGS = 3;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (isInternal(exchange.getRequest().getURI().getRawPath())) {
            return ProblemWriter.write(exchange, ErrorCode.NOT_FOUND, "Resource not found");
        }
        return chain.filter(exchange);
    }

    static boolean isInternal(String rawPath) {
        String path = rawPath;
        for (int i = 0; i < MAX_DECODINGS && path.indexOf('%') >= 0; i++) {
            try {
                path = StringUtils.uriDecode(path, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException ex) {
                break;
            }
        }
        for (String segment : path.replace('\\', '/').split("/")) {
            int parameters = segment.indexOf(';');
            String name = parameters < 0 ? segment : segment.substring(0, parameters);
            if (name.strip().toLowerCase(Locale.ROOT).equals("internal")) {
                return true;
            }
        }
        return false;
    }
}
