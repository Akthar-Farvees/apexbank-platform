package lk.apexbank.common.client;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import lk.apexbank.common.web.CorrelationId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class OutboundHeadersInterceptorTest {

    private final RestClient.Builder builder = RestClient.builder().requestInterceptor(new OutboundHeadersInterceptor());
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final RestClient client = builder.build();

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        MDC.clear();
    }

    @Test
    void forwardsCorrelationIdAndCallerToken() {
        signIn();
        MDC.put(CorrelationId.MDC_KEY, "corr-1");
        server.expect(header(CorrelationId.HEADER, "corr-1"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer user-token"))
                .andRespond(withSuccess());

        client.get().uri("/x").retrieve().toBodilessEntity();

        server.verify();
    }

    @Test
    void neverReplacesAnExplicitAuthorizationHeader() {
        signIn();
        server.expect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token")).andRespond(withSuccess());

        client.get().uri("/x").headers(h -> h.setBearerAuth("service-token")).retrieve().toBodilessEntity();

        server.verify();
    }

    @Test
    void addsNothingOutsideARequest() {
        server.expect(headerDoesNotExist(HttpHeaders.AUTHORIZATION))
                .andExpect(headerDoesNotExist(CorrelationId.HEADER))
                .andRespond(withSuccess());

        client.get().uri("/x").retrieve().toBodilessEntity();

        server.verify();
    }

    private static void signIn() {
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(
                Jwt.withTokenValue("user-token").header("alg", "RS256").subject("u").build()));
    }
}
