package lk.apexbank.gateway;

import lk.apexbank.gateway.support.GatewayTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/** The test client plays the load balancer. */
@TestPropertySource(properties = "apexbank.gateway.trusted-proxies=127.0.0.0/8,::1/128")
class GatewayTrustedProxyTest extends GatewayTestBase {

    @Test
    void limitsByTheForwardedClientBehindATrustedProxy() {
        for (int i = 0; i < 5; i++) {
            login("198.51.100.7").expectStatus().isOk();
        }

        expectProblem(login("198.51.100.7"), 429, "RATE_LIMITED");
        // Values the client prepends are ignored: the proxy appended the real address last.
        expectProblem(login("203.0.113.1, 198.51.100.7"), 429, "RATE_LIMITED");
        login("198.51.100.8").expectStatus().isOk();
    }

    @Test
    void limitsRegistrationByTheForwardedClientToo() {
        for (int i = 0; i < 5; i++) {
            post("/api/v1/auth/register", "198.51.100.20").expectStatus().isOk();
        }

        expectProblem(post("/api/v1/auth/register", "203.0.113.1, 198.51.100.20"), 429, "RATE_LIMITED");
        post("/api/v1/auth/register", "198.51.100.21").expectStatus().isOk();
    }

    private WebTestClient.ResponseSpec login(String forwardedFor) {
        return post("/api/v1/auth/login", forwardedFor);
    }

    private WebTestClient.ResponseSpec post(String path, String forwardedFor) {
        return client.post().uri(path).header("X-Forwarded-For", forwardedFor).bodyValue("{}").exchange();
    }
}
