package lk.apexbank.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import lk.apexbank.payment.support.IntegrationTest;
import lk.apexbank.payment.support.Tokens;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

/** The payment note must not be written out, not even at DEBUG. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "logging.level.root=DEBUG")
@ExtendWith(OutputCaptureExtension.class)
class DebugLoggingIT extends IntegrationTest {

    @LocalServerPort
    private int port;

    @Test
    void neverLogsTheNoteTheMessageOrTheTokens(CapturedOutput output) throws Exception {
        UUID a = fundedCustomer("10000.00");
        UUID b = customerWithWallet();
        String token = Tokens.user(a.toString());
        String body = paymentBody(b, "4321.00", "SecretNote-zq");

        assertThat(send("/api/v1/payments", token, "log-1", body)).isEqualTo(201);
        assertThat(send("/api/v1/payments", token, "log-1", body)).isEqualTo(201);
        assertThat(send("/api/v1/payments", token, "log-2", paymentBody(b, "1.00", "SecretNote-zq".repeat(20))))
                .isEqualTo(400);
        await().atMost(Duration.ofSeconds(10)).until(() -> NOTIFICATIONS.getAllServeEvents().size() >= 3);

        // What the stubs log is not the service's doing.
        String logs = output.getAll().lines()
                .filter(line -> !line.contains("wiremock"))
                .collect(java.util.stream.Collectors.joining("\n"));
        assertThat(logs)
                .contains("Payment posted paymentId=****", "sender=****" + a.toString().substring(32))
                .doesNotContain("SecretNote-zq", "You sent LKR", token, Tokens.SERVICE_TOKEN);
        assertThat(logs.lines().filter(line -> line.contains("Payment posted")))
                .allSatisfy(line -> assertThat(line).doesNotContain(a.toString()));
    }

    private int send(String path, String token, String key, String body) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        }
    }
}
