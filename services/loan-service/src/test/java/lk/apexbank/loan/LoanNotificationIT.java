package lk.apexbank.loan;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import lk.apexbank.loan.support.IntegrationTest;
import lk.apexbank.loan.support.Tokens;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;

@ExtendWith(OutputCaptureExtension.class)
class LoanNotificationIT extends IntegrationTest {

    @Test
    void reportsEachDecisionOnceWithTheServicesOwnToken() {
        UUID customer = UUID.randomUUID();
        String token = Tokens.user(customer.toString());

        var approved = apply(token, "a", application("50000.00", "6", "private-purpose"));
        apply(token, "a", application("50000.00", "6", "private-purpose"));
        var rejected = apply(token, "b", application("1.00", "6", "private-purpose"));

        await().atMost(Duration.ofSeconds(10)).until(() -> sent().size() == 2);
        await().during(Duration.ofMillis(500)).atMost(Duration.ofSeconds(2)).until(() -> sent().size() == 2);
        assertThat(sent()).allSatisfy(request -> {
            assertThat(request.getHeader("Authorization")).isEqualTo("Bearer " + Tokens.SERVICE_TOKEN);
            assertThat(request.getBodyAsString()).doesNotContain("private-purpose");
        });
        assertNotified("LOAN_APPROVED", customer, loanId(approved), approved.getHeader("X-Correlation-Id"));
        assertNotified("LOAN_REJECTED", customer, loanId(rejected), rejected.getHeader("X-Correlation-Id"));
    }

    @Test
    void doesNotKeepTheApplicantWaitingForASlowNotificationService() {
        NOTIFICATIONS.stubFor(com.github.tomakehurst.wiremock.client.WireMock
                .post(urlPathEqualTo(NOTIFICATIONS_PATH))
                .willReturn(aResponse().withStatus(201).withFixedDelay(10_000)));
        // The first application warms the application up, so that the timing measures only the waiting.
        apply(UUID.randomUUID(), "50000.00", "warm-up");
        long started = System.nanoTime();

        var response = apply(UUID.randomUUID(), "50000.00", "k");

        assertThat(body(response).get("status").asString()).isEqualTo("DISBURSED");
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(2));
    }

    @Test
    void keepsTheLoanAndLogsTheDropWhenNotificationFails(CapturedOutput output) {
        NOTIFICATIONS.stubFor(com.github.tomakehurst.wiremock.client.WireMock
                .post(urlPathEqualTo(NOTIFICATIONS_PATH))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
        UUID customer = UUID.randomUUID();

        var response = apply(customer, "50000.00", "k");

        assertThat(body(response).get("status").asString()).isEqualTo("DISBURSED");
        String masked = "Notification dropped type=LOAN_APPROVED customerId=****" + customer.toString().substring(32);
        await().atMost(Duration.ofSeconds(10)).until(() -> output.getAll().contains(masked));
    }

    private static List<LoggedRequest> sent() {
        return NOTIFICATIONS.findAll(postRequestedFor(urlPathEqualTo(NOTIFICATIONS_PATH)));
    }

    private static void assertNotified(String type, UUID customer, UUID loanId, String correlationId) {
        LoggedRequest request = sent().stream().filter(r -> r.getBodyAsString().contains(type)).findFirst()
                .orElseThrow();
        JsonNode body = JSON.readTree(request.getBodyAsString());
        assertThat(body.get("customerId").asString()).isEqualTo(customer.toString());
        assertThat(body.get("referenceId").asString()).isEqualTo(loanId.toString());
        assertThat(request.getHeader("X-Correlation-Id")).isEqualTo(correlationId);
    }
}
