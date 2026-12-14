package lk.apexbank.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import lk.apexbank.gateway.support.GatewayTestBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;
import reactor.core.publisher.Flux;

@TestPropertySource(properties = {
        "apexbank.gateway.rate-limit.login.per-minute=1000",
        "apexbank.gateway.rate-limit.register.per-minute=1000",
        "apexbank.gateway.allowed-origins=https://app.example.lk"})
class GatewayRoutingTest extends GatewayTestBase {

    private static final String USER = UUID.randomUUID().toString();

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/customers/me", "/api/v1/payments/abc", "/api/v1/wallets/me"})
    void routesAuthenticatedRequestsAndForwardsTokenAndCorrelationId(String path) {
        String token = userToken(USER);

        authorized(path, token).header("X-Correlation-Id", "corr-1").exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Correlation-Id", "corr-1");

        BACKEND.verify(getRequestedFor(urlPathEqualTo(path))
                .withHeader("Authorization", equalTo("Bearer " + token))
                .withHeader("X-Correlation-Id", equalTo("corr-1")));
    }

    @Test
    void createsACorrelationIdAndReplacesAnUnsafeOne() {
        client.get().uri("/.well-known/jwks.json").header("X-Correlation-Id", "bad value!").exchange()
                .expectStatus().isOk()
                .expectHeader().value("X-Correlation-Id", id -> assertThat(UUID.fromString(id)).isNotNull());
    }

    @ParameterizedTest
    @CsvSource({"/api/v1/auth/register,Bearer garbage", "/api/v1/auth/login,Bearer garbage",
            "/api/v1/auth/login,Bearer !!!", "/api/v1/auth/register,Basic !!!"})
    void publicEndpointsIgnoreAnyAuthorizationHeader(String path, String authorization) {
        client.post().uri(path).header(HttpHeaders.AUTHORIZATION, authorization).bodyValue("{}").exchange()
                .expectStatus().isOk();

        IDENTITY.verify(postRequestedFor(urlPathEqualTo(path)).withoutHeader("Authorization"));
    }

    @Test
    void publicEndpointsIgnoreExpiredAndServiceTokens() {
        String expired = token(USER, c -> c.expirationTime(Date.from(Instant.now().minusSeconds(600))));
        for (String token : List.of(expired, userToken("svc:loan-service"))) {
            client.post().uri("/api/v1/auth/login").headers(h -> h.setBearerAuth(token)).bodyValue("{}").exchange()
                    .expectStatus().isOk();
            client.post().uri("/api/v1/auth/register").headers(h -> h.setBearerAuth(token)).bodyValue("{}")
                    .exchange().expectStatus().isOk();
            client.get().uri("/.well-known/jwks.json").headers(h -> h.setBearerAuth(token)).exchange()
                    .expectStatus().isOk();
        }
        IDENTITY.verify(2, postRequestedFor(urlPathEqualTo("/api/v1/auth/login")));
    }

    @Test
    void requiresATokenOnEverythingElse() {
        problem(client.get().uri("/api/v1/customers/me").exchange(), 401, "UNAUTHENTICATED")
                .jsonPath("$.instance").isEqualTo("/api/v1/customers/me");
        problem(client.get().uri("/api/v1/auth/anything").exchange(), 401, "UNAUTHENTICATED");
        problem(client.get().uri("/actuator/info").exchange(), 401, "UNAUTHENTICATED");
        BACKEND.verify(0, anyRequestedFor(anyUrl()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/customers/me", "/api/v1/loans", "/api/v1/payments/1", "/api/v1/wallets/me",
            "/api/v1/notifications/me", "/api/v1/auth/anything"})
    void refusesServiceTokens(String path) {
        problem(authorized(path, userToken("svc:loan-service")).exchange(), 401, "UNAUTHENTICATED");
        BACKEND.verify(0, anyRequestedFor(anyUrl()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"issuer", "audience", "expired", "no-expiry", "malformed", "forged"})
    void refusesInvalidTokens(String fault) {
        String token = switch (fault) {
            case "issuer" -> token(USER, c -> c.issuer("someone-else"));
            case "audience" -> token(USER, c -> c.audience("another-api"));
            case "expired" -> token(USER, c -> c.expirationTime(Date.from(Instant.now().minusSeconds(600))));
            case "no-expiry" -> token(USER, c -> c.expirationTime(null));
            case "forged" -> userToken(USER).substring(0, userToken(USER).lastIndexOf('.') + 1) + "AAAA";
            default -> "not-a-jwt";
        };

        problem(authorized("/api/v1/customers/me", token).exchange(), 401, "UNAUTHENTICATED");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/internal", "/internal/v1/service-tokens", "/%69nternal/v1/service-tokens",
            "/%2569nternal/v1/x", "/INTERNAL/v1/x", "/internal%2Fv1%2Fservice-tokens", "/%2Finternal/v1/x",
            "//internal/v1/service-tokens", "//internal//v1", "/internal;a=b/v1/x",
            "/api/v1/customers/../../../internal/v1/x", "/api/v1/customers/%2e%2e/%2e%2e/internal/v1/x",
            "/api/v1/customers/..%2F..%2Finternal%2Fv1", "/api/v1/customers//internal"})
    void neverRoutesInternalPaths(String path) {
        URI uri = URI.create("http://localhost:" + port + path);
        for (HttpMethod method : List.of(HttpMethod.GET, HttpMethod.POST)) {
            problem(client.method(method).uri(uri).headers(h -> h.setBearerAuth(userToken(USER))).exchange(),
                    404, "NOT_FOUND");
        }
        BACKEND.verify(0, anyRequestedFor(anyUrl()));
        IDENTITY.verify(0, postRequestedFor(anyUrl()));
    }

    @Test
    void reportsUnknownPathsAsNotFound() {
        problem(authorized("/api/v1/unknown", userToken(USER)).exchange(), 404, "NOT_FOUND");
    }

    @Test
    void reportsFirewallRejectionsAsProblemDetail() {
        URI traversal = URI.create("http://localhost:" + port + "/api/v1/customers/..%2F..%2Fx");

        problem(client.get().uri(traversal).exchange(), 400, "VALIDATION_FAILED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/loans", "/api/v1/notifications/me"})
    void reportsAStoppedOrMissingServiceAs503(String path) {
        problem(authorized(path, userToken(USER)).exchange(), 503, "DOWNSTREAM_UNAVAILABLE")
                .jsonPath("$.detail").isEqualTo("A required service is unavailable");
    }

    @Test
    void reportsASlowServiceAs503() {
        BACKEND.stubFor(get(urlPathEqualTo("/api/v1/customers/me")).atPriority(1)
                .willReturn(aResponse().withFixedDelay(3000)));

        problem(authorized("/api/v1/customers/me", userToken(USER)).exchange(), 503, "DOWNSTREAM_UNAVAILABLE");
    }

    @Test
    void passesAServicesOwnErrorThrough() {
        BACKEND.stubFor(get(urlPathEqualTo("/api/v1/customers/me")).atPriority(1)
                .willReturn(aResponse().withStatus(422).withBody("from the service")));

        authorized("/api/v1/customers/me", userToken(USER)).exchange()
                .expectStatus().isEqualTo(422).expectBody(String.class).isEqualTo("from the service");
    }

    @Test
    void refusesADeclaredBodyOverOneMegabyte() {
        problem(client.post().uri("/api/v1/auth/register").bodyValue(new byte[1024 * 1024 + 1]).exchange(),
                413, "PAYLOAD_TOO_LARGE");
        IDENTITY.verify(0, postRequestedFor(anyUrl()));
    }

    @Test
    void refusesAChunkedBodyOverOneMegabyte() {
        problem(chunked(17).exchange(), 413, "PAYLOAD_TOO_LARGE");
        IDENTITY.verify(0, postRequestedFor(anyUrl()));
    }

    @Test
    void forwardsBodiesUpToTheLimit() {
        chunked(16).exchange().expectStatus().isOk();
        client.post().uri("/api/v1/auth/register").bodyValue(new byte[1024 * 1024]).exchange()
                .expectStatus().isOk();

        assertThat(IDENTITY.getAllServeEvents()).extracting(e -> e.getRequest().getBody().length)
                .containsExactly(1024 * 1024, 1024 * 1024);
    }

    @Test
    void deniesCrossOriginRequestsFromUnlistedOrigins() {
        problem(client.get().uri("/.well-known/jwks.json").header(HttpHeaders.ORIGIN, "https://evil.example")
                .exchange(), 403, "FORBIDDEN");
    }

    @Test
    void answersPreflightForAListedOriginWithoutAToken() {
        client.options().uri("/api/v1/customers/me")
                .header(HttpHeaders.ORIGIN, "https://app.example.lk")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "https://app.example.lk")
                .expectHeader().exists("X-Correlation-Id");
        client.get().uri("/.well-known/jwks.json").header(HttpHeaders.ORIGIN, "https://app.example.lk").exchange()
                .expectStatus().isOk();
    }

    @Test
    void reportsHealthWithoutAToken() {
        client.get().uri("/actuator/health").header(HttpHeaders.AUTHORIZATION, "Bearer garbage").exchange()
                .expectStatus().isOk().expectBody().jsonPath("$.status").isEqualTo("UP");
    }

    private WebTestClient.RequestHeadersSpec<?> authorized(String path, String token) {
        return client.get().uri(path).headers(h -> h.setBearerAuth(token));
    }

    /** A body of the given number of 64 KiB chunks, sent without a Content-Length. */
    private WebTestClient.RequestHeadersSpec<?> chunked(int chunks) {
        DataBuffer chunk = DefaultDataBufferFactory.sharedInstance.wrap(new byte[64 * 1024]);
        return client.post().uri("/api/v1/auth/register")
                .body(BodyInserters.fromDataBuffers(Flux.range(0, chunks)
                        .map(i -> DefaultDataBufferFactory.sharedInstance.wrap(chunk.asByteBuffer()))));
    }
}
