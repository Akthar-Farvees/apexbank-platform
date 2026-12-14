package lk.apexbank.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import lk.apexbank.notification.support.Tokens;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class NotificationApplicationIT {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16.16-alpine3.24");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("NOTIFICATION_DB_PASSWORD", postgres::getPassword);
        registry.add("IDENTITY_JWKS_URI", Tokens::jwksUri);
    }

    @Test
    void storesANotificationAndItsAuditRecord() throws Exception {
        UUID customer = UUID.randomUUID();
        UUID reference = UUID.randomUUID();

        var response = deliver(customer, "LOAN_APPROVED", "Loan approved", "Your loan was approved.", reference);

        assertThat(response.getStatus()).isEqualTo(201);
        String payload = jdbc.queryForObject(
                "select payload::text from audit_record where customer_id = ? and event_type = 'LOAN_APPROVED' "
                        + "and reference_id = ?", String.class, customer, reference);
        assertThat(JSON.readTree(payload).get("notificationId")).isEqualTo(body(response).get("notificationId"));
        assertThat(payload).contains("Your loan was approved.");
        assertThat(body(list(customer, "")).get("content").get(0)).isEqualTo(body(response));
    }

    @Test
    void answersARepeatWithTheOriginalAndStoresNothingMore() throws Exception {
        UUID customer = UUID.randomUUID();
        UUID reference = UUID.randomUUID();
        var first = deliver(customer, "PAYMENT_SENT", "Sent", "First wording", reference);

        var repeat = deliver(customer, "PAYMENT_SENT", "Sent", "Different wording", reference);

        assertThat(repeat.getStatus()).isEqualTo(first.getStatus()).isEqualTo(201);
        assertThat(repeat.getContentAsString()).isEqualTo(first.getContentAsString());
        assertThat(counts(customer)).containsExactly(1, 1);
        // Another type, reference or customer is another event.
        deliver(customer, "PAYMENT_RECEIVED", "Got", "m", reference);
        deliver(customer, "PAYMENT_SENT", "Sent", "m", UUID.randomUUID());
        assertThat(counts(customer)).containsExactly(3, 3);
        UUID other = UUID.randomUUID();
        deliver(other, "PAYMENT_SENT", "Sent", "m", reference);
        assertThat(counts(other)).containsExactly(1, 1);
    }

    @Test
    void concurrentDeliveriesOfOneEventStoreItOnce() throws Exception {
        for (int round = 0; round < 5; round++) {
            UUID customer = UUID.randomUUID();
            UUID reference = UUID.randomUUID();
            var start = new CountDownLatch(1);
            List<MockHttpServletResponse> responses = new ArrayList<>();
            try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                List<Future<MockHttpServletResponse>> results = new ArrayList<>();
                for (int i = 0; i < 8; i++) {
                    results.add(executor.submit(() -> {
                        start.await();
                        return deliver(customer, "LOAN_DISBURSED", "t", "m", reference);
                    }));
                }
                start.countDown();
                for (var result : results) {
                    responses.add(result.get());
                }
            }

            assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsOnly(201);
            assertThat(responses.stream().map(r -> content(r)).distinct()).hasSize(1);
            assertThat(counts(customer)).containsExactly(1, 1);
        }
    }

    @Test
    void storesNeitherWhenTheAuditRecordCannotBeWritten() throws Exception {
        UUID customer = UUID.randomUUID();
        UUID reference = UUID.randomUUID();
        jdbc.execute("alter table audit_record add constraint no_audit check (false) not valid");
        try {
            assertThat(deliver(customer, "LOAN_REJECTED", "t", "m", reference).getStatus()).isEqualTo(500);
            assertThat(counts(customer)).containsExactly(0, 0);
        } finally {
            jdbc.execute("alter table audit_record drop constraint no_audit");
        }

        // So the retry stores both.
        assertThat(deliver(customer, "LOAN_REJECTED", "t", "m", reference).getStatus()).isEqualTo(201);
        assertThat(counts(customer)).containsExactly(1, 1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "update audit_record set event_type = 'X'",
            "delete from audit_record",
            "update audit_record set event_type = 'X' where false",
            "delete from audit_record where false",
            "truncate audit_record"})
    void keepsTheAuditTrailAppendOnly(String statement) throws Exception {
        UUID customer = UUID.randomUUID();
        deliver(customer, "LOAN_APPROVED", "t", "m", UUID.randomUUID());

        assertThatThrownBy(() -> jdbc.execute(statement)).hasMessageContaining("audit_record is append-only");

        assertThat(counts(customer)).containsExactly(1, 1);
    }

    @Test
    void listsOwnNotificationsNewestFirstInPages() throws Exception {
        UUID me = UUID.randomUUID();
        for (String title : List.of("first", "second", "third")) {
            deliver(me, "PAYMENT_SENT", title, "m", UUID.randomUUID());
        }
        deliver(UUID.randomUUID(), "PAYMENT_SENT", "someone else's", "m", UUID.randomUUID());

        JsonNode firstPage = body(list(me, "?size=2"));
        JsonNode secondPage = body(list(me, "?size=2&page=1"));

        assertThat(titles(firstPage)).containsExactly("third", "second");
        assertThat(titles(secondPage)).containsExactly("first");
        assertThat(firstPage.get("totalElements").asInt()).isEqualTo(3);
        assertThat(firstPage.get("totalPages").asInt()).isEqualTo(2);
        assertThat(body(list(UUID.randomUUID(), "")).get("content")).isEmpty();
    }

    @Test
    void decidesAccessFromRealTokens() throws Exception {
        String body = request(UUID.randomUUID(), "LOAN_APPROVED", "t", "m", UUID.randomUUID());

        assertThat(post(body, Tokens.service("payment-service", "notifications:send")).getStatus()).isEqualTo(201);
        for (String token : List.of(Tokens.user(UUID.randomUUID().toString()),
                Tokens.service("loan-service", "payments:disburse"), Tokens.service("loan-service"))) {
            var response = post(body, token);
            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(body(response).get("errorCode").asString()).isEqualTo("FORBIDDEN");
        }
        String expired = Tokens.token("svc:loan-service", c -> c.claim("scope", List.of("notifications:send"))
                .expirationTime(new java.util.Date(System.currentTimeMillis() - 600_000)));
        assertThat(post(body, expired).getStatus()).isEqualTo(401);
    }

    @Test
    void reportsHealthWithoutAuthentication() throws Exception {
        assertThat(mvc.perform(MockMvcRequestBuilders.get("/actuator/health")).andReturn().getResponse()
                .getStatus()).isEqualTo(200);
    }

    private List<Integer> counts(UUID customer) {
        return List.of(
                jdbc.queryForObject("select count(*) from notification where customer_id = ?", Integer.class, customer),
                jdbc.queryForObject("select count(*) from audit_record where customer_id = ?", Integer.class, customer));
    }

    private static String request(UUID customer, String type, String title, String message, UUID reference) {
        return """
                {"customerId":"%s","type":"%s","title":"%s","message":"%s","referenceId":"%s"}"""
                .formatted(customer, type, title, message, reference);
    }

    private MockHttpServletResponse deliver(UUID customer, String type, String title, String message, UUID reference)
            throws Exception {
        return post(request(customer, type, title, message, reference),
                Tokens.service("loan-service", "payments:disburse", "notifications:send"));
    }

    private MockHttpServletResponse post(String body, String token) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.post("/internal/v1/notifications")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)).andReturn().getResponse();
    }

    private MockHttpServletResponse list(UUID customer, String query) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.get("/api/v1/notifications/me" + query)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + Tokens.user(customer.toString())))
                .andReturn().getResponse();
    }

    private static List<String> titles(JsonNode page) {
        return page.get("content").valueStream().map(n -> n.get("title").asString()).toList();
    }

    private static String content(MockHttpServletResponse response) {
        try {
            return response.getContentAsString();
        } catch (java.io.UnsupportedEncodingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static JsonNode body(MockHttpServletResponse response) {
        return JSON.readTree(content(response));
    }
}
