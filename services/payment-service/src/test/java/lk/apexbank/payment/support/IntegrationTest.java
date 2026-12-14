package lk.apexbank.payment.support;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.io.UnsupportedEncodingException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The whole service against a real PostgreSQL, with identity and notification stubbed over HTTP. After
 * every test the ledger must still add up.
 */
@SpringBootTest
@AutoConfigureMockMvc
public abstract class IntegrationTest {

    protected static final JsonMapper JSON = JsonMapper.builder().build();
    protected static final WireMockServer NOTIFICATIONS = notifications();

    // Started once for all test classes, as the cached application context outlives each of them.
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16.16-alpine3.24");

    static {
        POSTGRES.start();
    }

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JdbcTemplate jdbc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        String clientSecret = UUID.randomUUID().toString();
        registry.add("PAYMENT_DB_PASSWORD", POSTGRES::getPassword);
        registry.add("PAYMENT_SERVICE_CLIENT_SECRET", () -> clientSecret);
        registry.add("IDENTITY_JWKS_URI", Tokens::jwksUri);
        registry.add("IDENTITY_SERVICE_URL", Tokens::identityUrl);
        registry.add("NOTIFICATION_SERVICE_URL", NOTIFICATIONS::baseUrl);
    }

    @BeforeEach
    void notificationServiceAnswers() {
        NOTIFICATIONS.resetAll();
        NOTIFICATIONS.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlPathEqualTo("/internal/v1/notifications"))
                .willReturn(aResponse().withStatus(201)));
    }

    @AfterEach
    void theLedgerStillAddsUp() {
        // The query of scripts/check-ledger.sh
        assertThat(jdbc.queryForObject("""
                select count(*) from (
                  select t.id from ledger_transaction t left join ledger_entry e on e.transaction_id = t.id
                  group by t.id
                  having count(e.id) <> 2
                      or count(*) filter (where e.direction = 'DEBIT') <> 1
                      or count(*) filter (where e.direction = 'CREDIT') <> 1
                      or coalesce(sum(e.amount) filter (where e.direction = 'DEBIT'), 0)
                         <> coalesce(sum(e.amount) filter (where e.direction = 'CREDIT'), 0)
                ) unbalanced""", Integer.class)).as("unbalanced transactions").isZero();
        // Every balance is exactly what its entries say, the pool starting from its seed.
        assertThat(jdbc.queryForObject("""
                select count(*) from wallet w where w.balance <>
                  case when w.type = 'SYSTEM' then 100000000.00 else 0 end
                  + coalesce((select sum(case when e.direction = 'CREDIT' then e.amount else -e.amount end)
                              from ledger_entry e where e.wallet_id = w.id), 0)""", Integer.class))
                .as("wallets that disagree with their entries").isZero();
    }

    // Requests

    protected MockHttpServletResponse send(MockHttpServletRequestBuilder request, String token) {
        try {
            if (token != null) {
                request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
            }
            return mvc.perform(request).andReturn().getResponse();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    protected MockHttpServletResponse get(String path, UUID customer) {
        return send(MockMvcRequestBuilders.get(path), Tokens.user(customer.toString()));
    }

    protected MockHttpServletResponse post(String path, String token, String key, String body) {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.post(path)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return send(request, token);
    }

    protected static String paymentBody(UUID recipient, String amount, String note) {
        return """
                {"recipientCustomerId":"%s","amount":%s,"currency":"LKR"%s}"""
                .formatted(recipient, amount, note == null ? "" : ",\"note\":\"" + note + "\"");
    }

    protected MockHttpServletResponse pay(UUID sender, UUID recipient, String amount, String key) {
        return post("/api/v1/payments", Tokens.user(sender.toString()), key, paymentBody(recipient, amount, null));
    }

    protected static String disbursementBody(UUID loanId, UUID customer, String amount) {
        return """
                {"loanId":"%s","customerId":"%s","amount":%s,"currency":"LKR"}""".formatted(loanId, customer, amount);
    }

    protected static String loanService() {
        return Tokens.service("loan-service", "payments:disburse", "notifications:send");
    }

    protected MockHttpServletResponse disburse(UUID loanId, UUID customer, String amount, String key) {
        return post("/internal/v1/disbursements", loanService(), key, disbursementBody(loanId, customer, amount));
    }

    /** A new customer whose wallet holds the amount, paid in as a loan. */
    protected UUID fundedCustomer(String amount) {
        UUID customer = UUID.randomUUID();
        UUID loan = UUID.randomUUID();
        assertThat(disburse(loan, customer, amount, "loan-" + loan).getStatus()).isEqualTo(201);
        return customer;
    }

    protected UUID customerWithWallet() {
        UUID customer = UUID.randomUUID();
        assertThat(get("/api/v1/wallets/me", customer).getStatus()).isEqualTo(200);
        return customer;
    }

    protected BigDecimal balance(UUID customer) {
        return jdbc.queryForObject("select balance from wallet where customer_id = ?", BigDecimal.class, customer);
    }

    protected int transfersFrom(UUID customer) {
        return jdbc.queryForObject("""
                select count(*) from ledger_entry e
                join wallet w on w.id = e.wallet_id join ledger_transaction t on t.id = e.transaction_id
                where w.customer_id = ? and e.direction = 'DEBIT' and t.type = 'TRANSFER'""",
                Integer.class, customer);
    }

    // Responses

    protected static String text(MockHttpServletResponse response) {
        try {
            return response.getContentAsString();
        } catch (UnsupportedEncodingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    protected static JsonNode body(MockHttpServletResponse response) {
        return JSON.readTree(text(response));
    }

    protected static void assertProblem(MockHttpServletResponse response, int status, String errorCode) {
        assertThat(response.getStatus()).as(text(response)).isEqualTo(status);
        assertThat(body(response).get("errorCode").asString()).isEqualTo(errorCode);
    }

    /** Runs the calls as nearly at once as possible. */
    protected static <T> List<T> concurrently(int count, IntFunction<Callable<T>> calls)
            throws InterruptedException, ExecutionException {
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                Callable<T> call = calls.apply(i);
                futures.add(executor.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        }
    }

    private static WireMockServer notifications() {
        WireMockServer server = new WireMockServer(options().dynamicPort());
        server.start();
        return server;
    }
}
