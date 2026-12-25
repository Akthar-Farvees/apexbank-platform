package lk.apexbank.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import lk.apexbank.notification.support.Tokens;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import software.amazon.awssdk.auth.credentials.AwsSessionCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The aws profile against a local stand-in for Secrets Manager and SQS. The stand-in hands out what a test
 * queues and records what is deleted; redelivery and the dead-letter queue are SQS's own work, not shown here.
 */
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class NotificationQueueIT {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ATTRIBUTES_MD5 = attributesMd5();

    private static final String DB_PASSWORD = "SecretDbPassword-zq";

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16.16-alpine3.24")
            .withPassword(DB_PASSWORD);

    private static final BlockingQueue<Map<String, Object>> queued = new LinkedBlockingQueue<>();
    private static final List<String> deleted = new CopyOnWriteArrayList<>();
    private static HttpServer aws;
    private static ConfigurableApplicationContext context;
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void start() throws IOException {
        aws = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        aws.createContext("/", NotificationQueueIT::answer);
        aws.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        aws.start();
        String endpoint = "http://localhost:" + aws.getAddress().getPort();
        context = SpringApplication.run(NotificationApplication.class,
                "--spring.profiles.active=aws",
                "--server.port=0",
                "--logging.level.root=DEBUG",
                "--IDENTITY_JWKS_URI=" + Tokens.jwksUri(),
                "--spring.cloud.aws.endpoint=" + endpoint,
                "--spring.cloud.aws.region.static=ap-southeast-2",
                "--spring.cloud.aws.credentials.access-key=test",
                "--spring.cloud.aws.credentials.secret-key=test");
        jdbc = context.getBean(JdbcTemplate.class);
    }

    @AfterAll
    static void stop() {
        if (context != null) {
            context.close();
        }
        aws.stop(0);
    }

    @Test
    void neverLogsASecretsManagerResponseAtRootDebug(CapturedOutput output) {
        // Startup reads the secret before the log levels apply, so it is read again here. By a new client: the HTTP
        // client decides whether to log the traffic when it opens a connection, and startup's is already open.
        String token = "SecretSessionToken-zq";
        int before = output.getAll().length();

        String secret;
        try (SecretsManagerClient secrets = SecretsManagerClient.builder()
                .endpointOverride(URI.create("http://localhost:" + aws.getAddress().getPort()))
                .region(Region.AP_SOUTHEAST_2)
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsSessionCredentials.create("test", "test", token)))
                .build()) {
            secret = secrets.getSecretValue(request -> request.secretId("apexbank/notification/db")).secretString();
        }

        assertThat(secret).contains("spring.datasource.password", DB_PASSWORD);
        String logged = output.getAll().substring(before);
        assertThat(LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME).isDebugEnabled()).isTrue();
        // The token is in a request header and in the signer's canonical request (DefaultV4RequestSigner).
        assertThat(logged).doesNotContain("spring.datasource.password", DB_PASSWORD, token);
    }

    @Test
    void storesAMessageOnceHoweverOftenItIsDelivered(CapturedOutput output) {
        UUID customer = UUID.randomUUID();
        String id = UUID.randomUUID().toString();
        String body = body(customer, UUID.randomUUID(), "LOAN_APPROVED");

        String first = deliver(id, body);
        awaitDeleted(first);
        String second = deliver(id, body);
        awaitDeleted(second);

        assertThat(count("notification", customer)).isOne();
        assertThat(count("audit_record", customer)).isOne();
        assertThat(jdbc.queryForObject("select count(*) from processed_messages where message_id = ?",
                Integer.class, id)).isOne();
        assertThat(output.getAll()).contains("Repeated message ignored messageId=" + id, "it-correlation-id");
    }

    @Test
    void keepsAMessageThatFailsSoThatItIsDeliveredAgain(CapturedOutput output) {
        UUID customer = UUID.randomUUID();
        String id = UUID.randomUUID().toString();
        String body = body(customer, UUID.randomUUID(), "PAYMENT_SENT");
        jdbc.execute("alter table audit_record add constraint no_audit check (false) not valid");
        String failed;
        try {
            failed = deliver(id, body);
            await().atMost(Duration.ofSeconds(20))
                    .until(() -> output.getAll().contains("Message not handled messageId=" + id));
        } finally {
            jdbc.execute("alter table audit_record drop constraint no_audit");
        }
        assertThat(count("notification", customer)).isZero();

        // The redelivery: the ID was not recorded by the failed attempt.
        String redelivered = deliver(id, body);
        awaitDeleted(redelivered);

        assertThat(count("notification", customer)).isOne();
        assertThat(deleted).doesNotContain(failed);
    }

    @Test
    void keepsAnInvalidMessageAndNeverLogsItsText(CapturedOutput output) {
        List<String> ids = new ArrayList<>();
        List<String> receipts = new ArrayList<>();
        UUID customer = UUID.randomUUID();
        for (String body : List.of(
                body(customer, UUID.randomUUID(), "NOT_A_TYPE"),
                body(customer, UUID.randomUUID(), "LOAN_APPROVED").replace("{", "{\"extra\":1,"),
                "SecretMessage-zq not JSON",
                "null")) {
            String id = UUID.randomUUID().toString();
            ids.add(id);
            receipts.add(deliver(id, body));
        }

        await().atMost(Duration.ofSeconds(20)).until(() -> ids.stream()
                .allMatch(id -> output.getAll().contains("Message not handled messageId=" + id)));
        // A valid message after them shows that the listener carried on, and that deletes do arrive.
        awaitDeleted(deliver(UUID.randomUUID().toString(), body(customer, UUID.randomUUID(), "PAYMENT_RECEIVED")));

        assertThat(count("notification", customer)).isOne();
        assertThat(deleted).doesNotContainAnyElementsOf(receipts);
        // Every line: the root logger is at DEBUG here, so this covers the libraries that carry the messages.
        assertThat(output.getAll())
                .contains("\"level\":\"DEBUG\"", "Message not handled", "Error processing message")
                .doesNotContain("SecretTitle-zq", "SecretMessage-zq");
    }

    private static String body(UUID customer, UUID reference, String type) {
        return """
                {"customerId":"%s","type":"%s","title":"SecretTitle-zq","message":"SecretMessage-zq",\
                "referenceId":"%s"}""".formatted(customer, type, reference);
    }

    /** @return the receipt handle of this delivery */
    private static String deliver(String messageId, String body) {
        String receipt = UUID.randomUUID().toString();
        queued.add(Map.of("MessageId", messageId, "ReceiptHandle", receipt, "Body", body, "MD5OfBody", md5(body.getBytes(StandardCharsets.UTF_8)), "MD5OfMessageAttributes", ATTRIBUTES_MD5,
                "MessageAttributes",
                Map.of("X-Correlation-Id", Map.of("DataType", "String", "StringValue", "it-correlation-id"))));
        return receipt;
    }

    private static void awaitDeleted(String receipt) {
        await().atMost(Duration.ofSeconds(20)).until(() -> deleted.contains(receipt));
    }

    private static int count(String table, UUID customer) {
        return jdbc.queryForObject("select count(*) from " + table + " where customer_id = ?", Integer.class,
                customer);
    }

    /** As SQS computes it: each name, type and value with its length, and 1 for a string value. */
    private static String attributesMd5() {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            field(out, "X-Correlation-Id");
            field(out, "String");
            out.writeByte(1);
            field(out, "it-correlation-id");
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        return md5(bytes.toByteArray());
    }

    private static void field(DataOutputStream out, String value) throws IOException {
        out.writeInt(value.length());
        out.writeBytes(value);
    }

    private static String md5(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void answer(HttpExchange exchange) throws IOException {
        String target = exchange.getRequestHeaders().getFirst("X-Amz-Target");
        JsonNode request = JSON.readTree(exchange.getRequestBody().readAllBytes());
        Object response = switch (target.substring(target.indexOf('.') + 1)) {
            case "GetSecretValue" -> Map.of("Name", "apexbank/notification/db", "SecretString",
                    JSON.writeValueAsString(Map.of(
                            "spring.datasource.url", postgres.getJdbcUrl(),
                            "spring.datasource.username", postgres.getUsername(),
                            "spring.datasource.password", postgres.getPassword())));
            case "GetQueueUrl" -> Map.of("QueueUrl",
                    "http://localhost:" + aws.getAddress().getPort() + "/000000000000/apexbank-notifications");
            case "ReceiveMessage" -> received();
            case "DeleteMessage" -> {
                deleted.add(request.get("ReceiptHandle").asString());
                yield Map.of();
            }
            case "DeleteMessageBatch" -> {
                List<Map<String, String>> successful = new ArrayList<>();
                request.get("Entries").forEach(entry -> {
                    deleted.add(entry.get("ReceiptHandle").asString());
                    successful.add(Map.of("Id", entry.get("Id").asString()));
                });
                yield Map.of("Successful", successful, "Failed", List.of());
            }
            default -> Map.of();
        };
        byte[] body = JSON.writeValueAsBytes(response);
        exchange.getResponseHeaders().add("Content-Type", "application/x-amz-json-1.0");
        exchange.sendResponseHeaders(200, body.length);
        try (var out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    /** A short long poll. */
    private static Map<String, Object> received() {
        try {
            Map<String, Object> message = queued.poll(200, TimeUnit.MILLISECONDS);
            return Map.of("Messages", message == null ? List.of() : List.of(message));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return Map.of();
        }
    }
}
