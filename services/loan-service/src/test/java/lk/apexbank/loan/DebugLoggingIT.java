package lk.apexbank.loan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.stream.Collectors;
import lk.apexbank.loan.support.IntegrationTest;
import lk.apexbank.loan.support.Tokens;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

/** The purpose, the customer's name and the tokens must not be written out, not even at DEBUG. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "logging.level.root=DEBUG",
        "apexbank.loan.disbursement.retry-interval=1h"})
@ExtendWith(OutputCaptureExtension.class)
class DebugLoggingIT extends IntegrationTest {

    @LocalServerPort
    private int port;

    @Test
    void neverLogsThePurposeTheNameOrTheTokens(CapturedOutput output) throws Exception {
        UUID customer = UUID.randomUUID();
        String token = Tokens.user(customer.toString());
        String body = application("4321.00", "6", "SecretPurpose-zq");

        assertThat(send(token, "log-1", body)).isEqualTo(201);
        assertThat(send(token, "log-2", application("54321.00", "6", "SecretPurpose-zq"))).isEqualTo(201);
        assertThat(send(token, "log-3", application("1.00", "6", "SecretPurpose-zq".repeat(20)))).isEqualTo(400);
        await().atMost(Duration.ofSeconds(10)).until(() -> NOTIFICATIONS.getAllServeEvents().size() >= 2);

        // What the stubs log is not the service's doing.
        String logs = output.getAll().lines()
                .filter(line -> !line.contains("wiremock"))
                .collect(Collectors.joining("\n"));
        assertThat(logs)
                .contains("Loan decided loanId=****", "customerId=****" + customer.toString().substring(32))
                .doesNotContain("SecretPurpose-zq", "Secret Name", token, Tokens.SERVICE_TOKEN);
        assertThat(logs.lines().filter(line -> line.contains("Loan decided") || line.contains("Disbursement ")))
                .allSatisfy(line -> assertThat(line).doesNotContain(customer.toString(), "54321", "4321.00"));
    }

    private int send(String token, String key, String body) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/loans"))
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
