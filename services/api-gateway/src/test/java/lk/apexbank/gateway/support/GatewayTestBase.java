package lk.apexbank.gateway.support;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * The running gateway in front of WireMock services. Tokens are signed with a key generated at test
 * runtime, whose public half the stub identity service publishes.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class GatewayTestBase {

    protected static final RSAKey KEY = key();
    protected static final WireMockServer IDENTITY = server();
    protected static final WireMockServer BACKEND = server();

    @LocalServerPort
    protected int port;

    protected WebTestClient client;

    @DynamicPropertySource
    static void services(DynamicPropertyRegistry registry) {
        registry.add("IDENTITY_SERVICE_URL", IDENTITY::baseUrl);
        registry.add("IDENTITY_JWKS_URI", () -> IDENTITY.baseUrl() + "/.well-known/jwks.json");
        registry.add("CUSTOMER_SERVICE_URL", BACKEND::baseUrl);
        registry.add("PAYMENT_SERVICE_URL", BACKEND::baseUrl);
        // Nothing listens on port 1, and .invalid never resolves: a stopped and a missing service.
        registry.add("LOAN_SERVICE_URL", () -> "http://127.0.0.1:1");
        registry.add("NOTIFICATION_SERVICE_URL", () -> "http://no-such-service.invalid:8085");
        registry.add("spring.cloud.gateway.server.webflux.httpclient.response-timeout", () -> "1s");
    }

    @BeforeEach
    void stubs() {
        IDENTITY.resetAll();
        BACKEND.resetAll();
        IDENTITY.stubFor(any(anyUrl()).atPriority(10).willReturn(okJson("{\"from\":\"identity\"}")));
        IDENTITY.stubFor(get(urlPathEqualTo("/.well-known/jwks.json")).atPriority(1)
                .willReturn(okJson(new JWKSet(KEY.toPublicJWK()).toString())));
        // Like the real services, which echo the correlation ID themselves.
        BACKEND.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(200)
                .withHeader("X-Correlation-Id", "echoed-by-service").withBody("backend")));
        client = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    protected static String userToken(String subject) {
        return token(subject, claims -> { });
    }

    protected static String token(String subject, Consumer<JWTClaimsSet.Builder> customizer) {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer("apexbank-identity")
                .audience("apexbank-api")
                .subject(subject)
                .claim("roles", List.of("CUSTOMER"))
                .expirationTime(Date.from(Instant.now().plusSeconds(300)));
        customizer.accept(claims);
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY.getKeyID()).build(),
                claims.build());
        try {
            jwt.sign(new RSASSASigner(KEY));
        } catch (JOSEException ex) {
            throw new IllegalStateException(ex);
        }
        return jwt.serialize();
    }

    protected static WebTestClient.BodyContentSpec expectProblem(WebTestClient.ResponseSpec response, int status,
            String errorCode) {
        return response.expectStatus().isEqualTo(status)
                .expectHeader().contentType("application/problem+json")
                .expectHeader().exists("X-Correlation-Id")
                .expectBody()
                .jsonPath("$.status").isEqualTo(status)
                .jsonPath("$.errorCode").isEqualTo(errorCode)
                .jsonPath("$.correlationId").isNotEmpty();
    }

    private static WireMockServer server() {
        WireMockServer server = new WireMockServer(options().dynamicPort());
        server.start();
        return server;
    }

    private static RSAKey key() {
        try {
            return new RSAKeyGenerator(2048).keyID("test-key").keyUse(KeyUse.SIGNATURE).generate();
        } catch (JOSEException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
