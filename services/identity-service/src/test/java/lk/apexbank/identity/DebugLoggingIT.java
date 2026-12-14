package lk.apexbank.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import lk.apexbank.identity.support.TestKeys;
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

/** A real server with everything at DEBUG, which is what someone troubleshooting might switch on. */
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
        TestKeys.register(registry);
    }

    @Test
    void doesNotLogARejectedOrAcceptedPasswordEvenAtDebug(CapturedOutput output) throws Exception {
        String email = "debug-" + UUID.randomUUID() + "@example.com";

        var rejected = register(email, "nouppercase-zq81");
        var tooShort = register(email, "Zq7-short");
        var accepted = register(email, "Accepted-pass-42");
        var login = post("/api/v1/auth/login",
                "{\"email\":\"%s\",\"password\":\"Accepted-pass-42\"}".formatted(email));

        assertThat(rejected.statusCode()).isEqualTo(400);
        assertThat(tooShort.statusCode()).isEqualTo(400);
        assertThat(accepted.statusCode()).isEqualTo(201);
        assertThat(login.statusCode()).isEqualTo(200);
        String token = login.body().split("\"accessToken\":\"")[1].split("\"")[0];
        assertThat(output.getAll())
                .contains("DEBUG")
                .doesNotContain("nouppercase-zq81", "Zq7-short", "Accepted-pass-42", token);
    }

    private HttpResponse<String> register(String email, String password) throws IOException, InterruptedException {
        return post("/api/v1/auth/register",
                "{\"email\":\"%s\",\"password\":\"%s\",\"fullName\":\"Nimal\"}".formatted(email, password));
    }

    private HttpResponse<String> post(String path, String body) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }
}
