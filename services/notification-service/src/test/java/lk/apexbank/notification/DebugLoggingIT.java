package lk.apexbank.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import lk.apexbank.notification.support.Tokens;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Titles and messages may hold personal data: not even DEBUG may write them out. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "logging.level.root=DEBUG")
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class DebugLoggingIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16.16-alpine3.24");

    @LocalServerPort
    private int port;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("NOTIFICATION_DB_PASSWORD", postgres::getPassword);
        registry.add("IDENTITY_JWKS_URI", Tokens::jwksUri);
    }

    @Test
    void logsTypeAndIdentifiersButNeverTheTitleOrMessage(CapturedOutput output) throws Exception {
        UUID customer = UUID.randomUUID();
        UUID reference = UUID.randomUUID();
        String service = Tokens.service("loan-service", "notifications:send");
        String user = Tokens.user(customer.toString());
        String body = """
                {"customerId":"%s","type":"LOAN_APPROVED","title":"SecretTitle-zq","message":"SecretMessage-zq",
                 "referenceId":"%s"}""".formatted(customer, reference);

        assertThat(send("/internal/v1/notifications", service, body)).isEqualTo(201);
        assertThat(send("/internal/v1/notifications", service, body)).isEqualTo(201);
        assertThat(send("/internal/v1/notifications", service, body.replace("SecretTitle-zq", "Long" + "q".repeat(120))))
                .isEqualTo(400);
        assertThat(send("/api/v1/notifications/me", user, null)).isEqualTo(200);

        assertThat(output.getAll())
                .contains("Notification sent type=LOAN_APPROVED", "Duplicate delivery ignored",
                        "referenceId=" + reference, "****" + customer.toString().substring(32))
                .doesNotContain("SecretTitle-zq", "SecretMessage-zq", "Longqqqq", service, user);
        assertThat(output.getAll().lines().filter(line -> line.contains("Notification sent")))
                .allSatisfy(line -> assertThat(line).doesNotContain(customer.toString()));
    }

    private int send(String path, String token, String body) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json");
        if (body != null) {
            request.POST(HttpRequest.BodyPublishers.ofString(body));
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
        }
    }
}
