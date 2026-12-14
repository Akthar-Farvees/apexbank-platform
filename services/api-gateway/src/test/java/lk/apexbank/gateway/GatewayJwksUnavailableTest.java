package lk.apexbank.gateway;

import java.util.UUID;
import lk.apexbank.gateway.support.GatewayTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "apexbank.gateway.jwks-uri=http://127.0.0.1:1/.well-known/jwks.json")
class GatewayJwksUnavailableTest extends GatewayTestBase {

    @Test
    void reports503WhenSigningKeysCannotBeFetched() {
        expectProblem(client.get().uri("/api/v1/customers/me")
                .headers(h -> h.setBearerAuth(userToken(UUID.randomUUID().toString()))).exchange(),
                503, "DOWNSTREAM_UNAVAILABLE");
    }
}
