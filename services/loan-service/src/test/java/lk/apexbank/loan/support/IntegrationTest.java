package lk.apexbank.loan.support;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;
import lk.apexbank.loan.client.ResilientCall;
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
 * The whole service against a real PostgreSQL, with the other services stubbed over HTTP. The retry job's
 * schedule is pushed out of the way: tests run it themselves.
 */
@SpringBootTest(properties = {
        "apexbank.loan.disbursement.retry-interval=1h",
        "apexbank.loan.calls.read-timeout=1s",
        "apexbank.loan.calls.retry-within=800ms",
        "apexbank.loan.calls.initial-backoff=10ms"})
@AutoConfigureMockMvc
public abstract class IntegrationTest {

    protected static final JsonMapper JSON = JsonMapper.builder().build();
    protected static final String DISBURSEMENTS = "/internal/v1/disbursements";
    protected static final String NOTIFICATIONS_PATH = "/internal/v1/notifications";

    protected static final WireMockServer CUSTOMERS = server();
    protected static final WireMockServer PAYMENTS = server();
    protected static final WireMockServer NOTIFICATIONS = server();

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

    @Autowired
    protected ResilientCall customerCalls;

    @Autowired
    protected ResilientCall paymentCalls;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        String clientSecret = UUID.randomUUID().toString();
        registry.add("LOAN_DB_PASSWORD", POSTGRES::getPassword);
        registry.add("LOAN_SERVICE_CLIENT_SECRET", () -> clientSecret);
        registry.add("IDENTITY_JWKS_URI", Tokens::jwksUri);
        registry.add("IDENTITY_SERVICE_URL", Tokens::identityUrl);
        registry.add("CUSTOMER_SERVICE_URL", CUSTOMERS::baseUrl);
        registry.add("PAYMENT_SERVICE_URL", PAYMENTS::baseUrl);
        registry.add("NOTIFICATION_SERVICE_URL", NOTIFICATIONS::baseUrl);
    }

    @BeforeEach
    void everythingWorks() {
        jdbc.update("delete from loan");
        customerCalls.reset();
        paymentCalls.reset();
        CUSTOMERS.resetAll();
        PAYMENTS.resetAll();
        NOTIFICATIONS.resetAll();
        kycIs("VERIFIED");
        paymentAnswers(aResponse().withStatus(201));
        NOTIFICATIONS.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlPathEqualTo(NOTIFICATIONS_PATH)).willReturn(aResponse().withStatus(201)));
    }

    // Stubs

    protected static void customerAnswers(ResponseDefinitionBuilder response) {
        CUSTOMERS.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(urlPathMatching("/internal/v1/customers/.*")).willReturn(response));
    }

    protected static void kycIs(String status) {
        customerAnswers(okJson("{\"customerId\":\"%s\",\"fullName\":\"Secret Name\",\"kycStatus\":\"%s\"}"
                .formatted(UUID.randomUUID(), status)));
    }

    protected static void paymentAnswers(ResponseDefinitionBuilder response) {
        PAYMENTS.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlPathEqualTo(DISBURSEMENTS)).willReturn(response));
    }

    protected static List<LoggedRequest> disbursementsOf(UUID loanId) {
        return PAYMENTS.findAll(postRequestedFor(urlPathEqualTo(DISBURSEMENTS))
                .withRequestBody(matchingJsonPath("$.loanId", equalTo(loanId.toString()))));
    }

    protected static int disbursementCalls() {
        return PAYMENTS.findAll(postRequestedFor(urlPathEqualTo(DISBURSEMENTS))).size();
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

    protected MockHttpServletResponse apply(String token, String key, String body) {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.post("/api/v1/loans")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return send(request, token);
    }

    protected MockHttpServletResponse apply(UUID customer, String amount, String key) {
        return apply(Tokens.user(customer.toString()), key, application(amount, "6", "Festival stock"));
    }

    protected static String application(String amount, String termMonths, String purpose) {
        return """
                {"amount":%s,"termMonths":%s,"purpose":"%s"}""".formatted(amount, termMonths, purpose);
    }

    protected int loans(UUID customer) {
        return jdbc.queryForObject("select count(*) from loan where customer_id = ?", Integer.class, customer);
    }

    protected String status(UUID loanId) {
        return jdbc.queryForObject("select status from loan where id = ?", String.class, loanId);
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

    protected static UUID loanId(MockHttpServletResponse response) {
        assertThat(response.getStatus()).as(text(response)).isEqualTo(201);
        return UUID.fromString(body(response).get("loanId").asString());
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

    private static WireMockServer server() {
        WireMockServer server = new WireMockServer(options().dynamicPort());
        server.start();
        return server;
    }
}
