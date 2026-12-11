package lk.apexbank.common.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import lk.apexbank.common.error.DownstreamUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

class ServiceTokenClientTest {

    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
    private static final String URL = "http://identity/internal/v1/service-tokens";

    private final String clientSecret = UUID.randomUUID().toString();
    private final RestClient.Builder builder = RestClient.builder().baseUrl("http://identity");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final Clock clock = mock(Clock.class);
    private final ServiceTokenClient client = new ServiceTokenClient(builder.build(), "loan-service",
            clientSecret, Duration.ofSeconds(30), clock);

    @Test
    void cachesTokenAndRefreshesBeforeExpiry() {
        String basic = "Basic " + Base64.getEncoder().encodeToString(
                ("loan-service:" + clientSecret).getBytes(StandardCharsets.ISO_8859_1));
        server.expect(requestTo(URL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, basic))
                .andRespond(token("first"));
        server.expect(requestTo(URL)).andRespond(token("second"));

        when(clock.instant()).thenReturn(START);
        assertThat(client.token()).isEqualTo("first");
        when(clock.instant()).thenReturn(START.plusSeconds(269));
        assertThat(client.token()).isEqualTo("first");
        when(clock.instant()).thenReturn(START.plusSeconds(270));
        assertThat(client.token()).isEqualTo("second");
        server.verify();
    }

    @Test
    void mapsIdentityFailureToDownstreamUnavailable() {
        server.expect(requestTo(URL)).andRespond(withServerError());
        when(clock.instant()).thenReturn(START);

        assertThatThrownBy(client::token).isInstanceOf(DownstreamUnavailableException.class);
    }

    @Test
    void treatsEmptyResponseAsUnavailable() {
        server.expect(requestTo(URL)).andRespond(withSuccess());
        when(clock.instant()).thenReturn(START);

        assertThatThrownBy(client::token).isInstanceOf(DownstreamUnavailableException.class);
    }

    private static ResponseCreator token(String value) {
        return withSuccess("{\"accessToken\":\"" + value + "\",\"tokenType\":\"Bearer\",\"expiresIn\":300}",
                MediaType.APPLICATION_JSON);
    }
}
