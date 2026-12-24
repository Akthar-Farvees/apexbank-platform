package lk.apexbank.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import lk.apexbank.identity.support.TestKeys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

/**
 * The aws profile against a local stand-in for Secrets Manager. Settings are command-line arguments because
 * config imports are resolved before {@code @DynamicPropertySource} applies.
 */
@Testcontainers
class AwsSecretsIT {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16.16-alpine3.24");

    private final Set<String> requested = ConcurrentHashMap.newKeySet();
    private Map<String, Map<String, String>> secrets;
    private HttpServer secretsManager;

    @BeforeEach
    void startSecretsManager() throws IOException {
        secrets = new ConcurrentHashMap<>(Map.of(
                "apexbank/identity/db", Map.of(
                        "spring.datasource.url", postgres.getJdbcUrl(),
                        "spring.datasource.username", postgres.getUsername(),
                        "spring.datasource.password", postgres.getPassword()),
                "apexbank/identity/jwt", Map.of(
                        "apexbank.jwt.private-key", TestKeys.privatePem(TestKeys.KEYS),
                        "apexbank.jwt.public-key", TestKeys.publicPem(TestKeys.KEYS)),
                "apexbank/loan/client", Map.of("LOAN_SERVICE_CLIENT_SECRET", TestKeys.LOAN_SECRET),
                "apexbank/payment/client", Map.of("PAYMENT_SERVICE_CLIENT_SECRET", TestKeys.PAYMENT_SECRET)));
        secretsManager = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        secretsManager.createContext("/", this::getSecretValue);
        secretsManager.start();
    }

    @AfterEach
    void stopSecretsManager() {
        secretsManager.stop(0);
    }

    @Test
    void takesDatabaseKeysAndClientSecretsFromSecretsManager() throws Exception {
        try (ConfigurableApplicationContext context = start("--spring.profiles.active=aws")) {
            String port = context.getEnvironment().getRequiredProperty("local.server.port");
            String base = "http://localhost:" + port;

            var jwks = send(HttpRequest.newBuilder(URI.create(base + "/.well-known/jwks.json")));
            String modulus = JSON.readTree(jwks.body()).get("keys").get(0).get("n").asString();

            assertThat(new BigInteger(1, Base64.getUrlDecoder().decode(modulus)))
                    .isEqualTo(((RSAPublicKey) TestKeys.KEYS.getPublic()).getModulus());
            assertThat(serviceToken(base, "loan-service", TestKeys.LOAN_SECRET)).isEqualTo(200);
            assertThat(serviceToken(base, "payment-service", TestKeys.PAYMENT_SECRET)).isEqualTo(200);
            assertThat(requested).containsExactlyInAnyOrderElementsOf(secrets.keySet());
        }
    }

    @Test
    void doesNotStartWhenASecretCannotBeRead() {
        secrets.remove("apexbank/payment/client");

        assertThatThrownBy(() -> start("--spring.profiles.active=aws").close())
                .hasStackTraceContaining("AwsSecretsManagerPropertySourceNotFoundException");
        assertThat(requested).contains("apexbank/payment/client");
    }

    @Test
    void doesNotCallSecretsManagerOutsideTheAwsProfile() {
        var arguments = new ArrayList<String>();
        secrets.values().forEach(secret -> secret.forEach((key, value) -> arguments.add("--" + key + "=" + value)));

        start(arguments.toArray(String[]::new)).close();

        assertThat(requested).isEmpty();
    }

    private ConfigurableApplicationContext start(String... extra) {
        var arguments = new ArrayList<>(List.of(
                "--server.port=0",
                "--apexbank.jwt.key-id=" + TestKeys.KEY_ID,
                "--spring.cloud.aws.secretsmanager.endpoint=http://localhost:" + secretsManager.getAddress().getPort(),
                "--spring.cloud.aws.region.static=ap-southeast-2",
                "--spring.cloud.aws.credentials.access-key=test",
                "--spring.cloud.aws.credentials.secret-key=test"));
        arguments.addAll(List.of(extra));
        return SpringApplication.run(IdentityApplication.class, arguments.toArray(String[]::new));
    }

    private void getSecretValue(HttpExchange exchange) throws IOException {
        String name = JSON.readTree(exchange.getRequestBody().readAllBytes()).get("SecretId").asString();
        requested.add(name);
        Map<String, String> secret = secrets.get(name);
        int status = secret == null ? 400 : 200;
        byte[] body = JSON.writeValueAsBytes(secret == null
                ? Map.of("__type", "AccessDeniedException", "message", "not allowed")
                : Map.of("Name", name, "SecretString", JSON.writeValueAsString(secret)));
        exchange.getResponseHeaders().add("Content-Type", "application/x-amz-json-1.1");
        exchange.sendResponseHeaders(status, body.length);
        try (var response = exchange.getResponseBody()) {
            response.write(body);
        }
    }

    private static int serviceToken(String base, String client, String secret) throws Exception {
        String basic = Base64.getEncoder().encodeToString((client + ":" + secret).getBytes(StandardCharsets.UTF_8));
        return send(HttpRequest.newBuilder(URI.create(base + "/internal/v1/service-tokens"))
                .header("Authorization", "Basic " + basic)
                .POST(HttpRequest.BodyPublishers.noBody()))
                .statusCode();
    }

    private static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
