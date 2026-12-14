package lk.apexbank.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.UUID;
import lk.apexbank.gateway.support.GatewayTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/** No trusted proxy, as locally. Each test gets fresh buckets. */
@TestPropertySource(properties = {
        "apexbank.gateway.rate-limit.user.capacity=3",
        "apexbank.gateway.rate-limit.user.per-second=1"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class GatewayRateLimitTest extends GatewayTestBase {

    @Test
    void sixthLoginInAMinuteIsRefused() {
        for (int i = 0; i < 5; i++) {
            post("/api/v1/auth/login", "10.0.0." + i).expectStatus().isOk();
        }

        // A different X-Forwarded-For or an encoded path does not buy more attempts.
        var sixth = post("/api/v1/auth/login", "10.0.0.99");
        sixth.expectHeader().value("Retry-After", s -> assertThat(Integer.parseInt(s)).isBetween(1, 60));
        expectProblem(sixth, 429, "RATE_LIMITED");
        expectProblem(post("/api/v1/auth/%6Cogin", "10.0.0.98"), 429, "RATE_LIMITED");
        IDENTITY.verify(5, postRequestedFor(urlPathEqualTo("/api/v1/auth/login")));
    }

    @Test
    void sixthRegistrationInAMinuteIsRefused() {
        for (int i = 0; i < 5; i++) {
            post("/api/v1/auth/register", "10.0.0." + i).expectStatus().isOk();
        }

        var sixth = post("/api/v1/auth/register", "10.0.0.99");
        sixth.expectHeader().value("Retry-After", s -> assertThat(Integer.parseInt(s)).isBetween(1, 60));
        expectProblem(sixth, 429, "RATE_LIMITED");
        expectProblem(post("/api/v1/auth/%72egister", "10.0.0.98"), 429, "RATE_LIMITED");
        IDENTITY.verify(5, postRequestedFor(urlPathEqualTo("/api/v1/auth/register")));
    }

    @Test
    void loginAndRegistrationHaveSeparateBuckets() {
        for (int i = 0; i < 5; i++) {
            post("/api/v1/auth/register", "10.0.0.1").expectStatus().isOk();
        }
        expectProblem(post("/api/v1/auth/register", "10.0.0.1"), 429, "RATE_LIMITED");

        for (int i = 0; i < 5; i++) {
            post("/api/v1/auth/login", "10.0.0.1").expectStatus().isOk();
        }
        expectProblem(post("/api/v1/auth/login", "10.0.0.1"), 429, "RATE_LIMITED");
    }

    @Test
    void limitsEachUserSeparately() {
        String first = userToken(UUID.randomUUID().toString());
        for (int i = 0; i < 3; i++) {
            me(first).expectStatus().isOk();
        }

        var refused = me(first);
        refused.expectHeader().valueEquals("Retry-After", "1");
        expectProblem(refused, 429, "RATE_LIMITED");
        me(userToken(UUID.randomUUID().toString())).expectStatus().isOk();
    }

    private WebTestClient.ResponseSpec post(String path, String forwardedFor) {
        return client.post().uri(URI.create("http://localhost:" + port + path))
                .header("X-Forwarded-For", forwardedFor).bodyValue("{}").exchange();
    }

    private WebTestClient.ResponseSpec me(String token) {
        return client.get().uri("/api/v1/customers/me").headers(h -> h.setBearerAuth(token)).exchange();
    }
}
