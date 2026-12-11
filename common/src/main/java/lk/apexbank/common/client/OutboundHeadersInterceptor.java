package lk.apexbank.common.client;

import java.io.IOException;
import lk.apexbank.common.web.CorrelationId;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Forwards the correlation ID and the caller's bearer token to another ApexBank service. An
 * {@code Authorization} header that is already set (for example a service token) is never replaced.
 *
 * <p>Add it only to clients that call ApexBank services: it sends the caller's token.
 */
public class OutboundHeadersInterceptor implements ClientHttpRequestInterceptor {

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        HttpHeaders headers = request.getHeaders();
        String correlationId = MDC.get(CorrelationId.MDC_KEY);
        if (correlationId != null) {
            headers.set(CorrelationId.HEADER, correlationId);
        }
        if (headers.getFirst(HttpHeaders.AUTHORIZATION) == null
                && SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken jwt) {
            headers.setBearerAuth(jwt.getToken().getTokenValue());
        }
        return execution.execute(request, body);
    }
}
