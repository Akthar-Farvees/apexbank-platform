package lk.apexbank.payment;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import lk.apexbank.payment.support.IntegrationTest;
import lk.apexbank.payment.support.Tokens;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;

@ExtendWith(OutputCaptureExtension.class)
class NotificationDeliveryIT extends IntegrationTest {

    private static final String PATH = "/internal/v1/notifications";

    @Test
    void tellsBothSidesOfATransferWithTheServicesOwnToken() {
        UUID a = fundedCustomer("20000.00");
        UUID b = customerWithWallet();

        var response = post("/api/v1/payments", Tokens.user(a.toString()), "n-1",
                paymentBody(b, "12500.50", "private-note"));
        String paymentId = body(response).get("paymentId").asString();

        JsonNode sent = awaitNotification(a, "PAYMENT_SENT");
        JsonNode received = awaitNotification(b, "PAYMENT_RECEIVED");
        assertThat(sent.get("referenceId").asString()).isEqualTo(paymentId);
        assertThat(sent.get("message").asString()).isEqualTo("You sent LKR 12,500.50.");
        assertThat(received.get("referenceId").asString()).isEqualTo(paymentId);
        assertThat(sent.toString() + received).doesNotContain("private-note");
        assertThat(requests(b)).singleElement().satisfies(request -> {
            assertThat(request.getHeader("Authorization")).isEqualTo("Bearer " + Tokens.SERVICE_TOKEN);
            // The request's correlation ID travels to the async thread.
            assertThat(request.getHeader("X-Correlation-Id")).isEqualTo(response.getHeader("X-Correlation-Id"));
        });
    }

    @Test
    void tellsTheBorrowerOnceHoweverOftenTheRequestIsRepeated() {
        UUID customer = UUID.randomUUID();
        UUID loan = UUID.randomUUID();

        var response = disburse(loan, customer, "5000.00", "loan-" + loan);
        disburse(loan, customer, "5000.00", "loan-" + loan);
        disburse(loan, customer, "5000.00", "another");

        JsonNode sent = awaitNotification(customer, "LOAN_DISBURSED");
        assertThat(sent.get("referenceId")).isEqualTo(body(response).get("disbursementId"));
        await().during(Duration.ofMillis(500)).atMost(Duration.ofSeconds(2))
                .until(() -> requests(customer).size() == 1);
    }

    @Test
    void sendsNothingForARefusedOrReplayedPayment() {
        UUID a = fundedCustomer("10.00");
        UUID b = customerWithWallet();
        pay(a, b, "10.00", "once");
        pay(a, b, "10.00", "once");
        pay(a, b, "10.00", "refused");

        awaitNotification(b, "PAYMENT_RECEIVED");
        await().during(Duration.ofMillis(500)).atMost(Duration.ofSeconds(2))
                .until(() -> requests(b).size() == 1);
    }

    @Test
    void doesNotKeepThePayerWaitingForASlowNotificationService() {
        NOTIFICATIONS.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlPathEqualTo(PATH))
                .willReturn(aResponse().withStatus(201).withFixedDelay(10_000)));
        UUID a = UUID.randomUUID();
        UUID b = customerWithWallet();
        UUID loan = UUID.randomUUID();
        disburse(loan, a, "100.00", "loan-" + loan);
        long started = System.nanoTime();

        var response = pay(a, b, "10.00", "slow");

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(2));
    }

    @Test
    void keepsThePaymentAndLogsTheDropWhenNotificationFails(CapturedOutput output) {
        NOTIFICATIONS.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlPathEqualTo(PATH))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
        UUID a = fundedCustomer("100.00");
        UUID b = customerWithWallet();

        var response = pay(a, b, "10.00", "down");

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(balance(a)).isEqualByComparingTo("90.00");
        String masked = "Notification dropped type=PAYMENT_RECEIVED customerId=****" + b.toString().substring(32);
        await().atMost(Duration.ofSeconds(10)).until(() -> output.getAll().contains(masked));
    }

    private static List<LoggedRequest> requests(UUID customer) {
        return NOTIFICATIONS.findAll(postRequestedFor(urlPathEqualTo(PATH))
                .withRequestBody(matchingJsonPath("$.customerId", equalTo(customer.toString()))));
    }

    private static JsonNode awaitNotification(UUID customer, String type) {
        await().atMost(Duration.ofSeconds(10))
                .until(() -> requests(customer).stream().anyMatch(r -> r.getBodyAsString().contains(type)));
        return JSON.readTree(requests(customer).stream()
                .filter(r -> r.getBodyAsString().contains(type))
                .findFirst().orElseThrow()
                .getBodyAsString());
    }
}
