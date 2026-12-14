package lk.apexbank.loan;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.util.List;
import java.util.UUID;
import lk.apexbank.loan.support.IntegrationTest;
import lk.apexbank.loan.support.Tokens;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.JsonNode;

class LoanApplicationIT extends IntegrationTest {

    @Test
    void approvesAndPaysOut() {
        UUID customer = UUID.randomUUID();
        String token = Tokens.user(customer.toString());

        var response = apply(token, "k-1", application("50000.00", "6", "Festival stock"));

        UUID loanId = loanId(response);
        assertThat(response.getHeader("Location")).isEqualTo("/api/v1/loans/" + loanId);
        assertThat(text(response)).contains("\"amount\":50000.00", "\"termMonths\":6", "\"status\":\"DISBURSED\"",
                "\"decision\":\"APPROVED\"", "\"decisionReasons\":[]", "\"interestRateMonthly\":0.015",
                "\"totalRepayable\":54500.00", "\"monthlyInstallment\":9083.33", "\"purpose\":\"Festival stock\"");
        // The KYC question is asked as the customer...
        LoggedRequest kyc = CUSTOMERS.findAll(anyRequestedFor(anyUrl())).getFirst();
        assertThat(kyc.getUrl()).isEqualTo("/internal/v1/customers/" + customer);
        assertThat(kyc.getHeader("Authorization")).isEqualTo("Bearer " + token);
        assertThat(kyc.getHeader("X-Correlation-Id")).isEqualTo(response.getHeader("X-Correlation-Id"));
        // ...and the money is moved as the service.
        assertThat(disbursementsOf(loanId)).singleElement().satisfies(request -> {
            assertThat(request.getHeader("Authorization")).isEqualTo("Bearer " + Tokens.SERVICE_TOKEN);
            assertThat(request.getHeader("Idempotency-Key")).isEqualTo("loan-" + loanId);
            assertThat(request.getHeader("X-Correlation-Id")).isEqualTo(response.getHeader("X-Correlation-Id"));
            JsonNode sent = JSON.readTree(request.getBodyAsString());
            assertThat(sent.get("customerId").asString()).isEqualTo(customer.toString());
            assertThat(sent.get("currency").asString()).isEqualTo("LKR");
            assertThat(request.getBodyAsString()).contains("\"amount\":50000.00");
        });
    }

    @ParameterizedTest
    @CsvSource({
            "VERIFIED,     4999.99,   REJECTED, AMOUNT_OUT_OF_RANGE",
            "VERIFIED,     5000.00,   APPROVED, ''",
            "VERIFIED,     100000.00, APPROVED, ''",
            "VERIFIED,     100000.01, REJECTED, AMOUNT_OUT_OF_RANGE",
            "VERIFIED,     0.01,      REJECTED, AMOUNT_OUT_OF_RANGE",
            "VERIFIED,     10000000,  REJECTED, AMOUNT_OUT_OF_RANGE",
            "REJECTED,     50000.00,  REJECTED, KYC_NOT_VERIFIED",
            "NOT_SUBMITTED,1.00,      REJECTED, 'KYC_NOT_VERIFIED,AMOUNT_OUT_OF_RANGE'"})
    void decidesByTheRules(String kyc, String amount, String decision, String reasons) {
        kycIs(kyc);

        var response = apply(UUID.randomUUID(), amount, "k");

        UUID loanId = loanId(response);
        JsonNode loan = body(response);
        assertThat(loan.get("decision").asString()).isEqualTo(decision);
        assertThat(loan.get("decisionReasons").valueStream().map(JsonNode::asString))
                .containsExactly(reasons.isEmpty() ? new String[0] : reasons.split(","));
        assertThat(disbursementsOf(loanId)).hasSize(decision.equals("APPROVED") ? 1 : 0);
        assertThat(loan.has("totalRepayable")).isEqualTo(decision.equals("APPROVED"));
    }

    @Test
    void treatsACustomerWithoutAProfileAsNotVerified() {
        customerAnswers(aResponse().withStatus(404));

        var response = apply(UUID.randomUUID(), "50000.00", "k");

        assertThat(body(response).get("status").asString()).isEqualTo("REJECTED");
        assertThat(text(response)).contains("KYC_NOT_VERIFIED");
        // A missing profile is an answer, not a fault: it is asked once.
        assertThat(CUSTOMERS.getAllServeEvents()).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({"500,0", "503,0", "401,0", "200,5000"})
    void storesNothingWhenKycCannotBeChecked(int status, int delay) {
        customerAnswers(aResponse().withStatus(status).withFixedDelay(delay));
        UUID customer = UUID.randomUUID();

        assertProblem(apply(customer, "50000.00", "later"), 503, "DOWNSTREAM_UNAVAILABLE");

        assertThat(loans(customer)).isZero();
        assertThat(disbursementCalls()).isZero();
        // Not worth repeating: a refusal, or an attempt that already took too long
        assertThat(CUSTOMERS.getAllServeEvents()).hasSize(status == 401 || delay > 0 ? 1 : 3);
        // The same key can simply be sent again.
        customerCalls.reset();
        kycIs("VERIFIED");
        assertThat(body(apply(customer, "50000.00", "later")).get("status").asString()).isEqualTo("DISBURSED");
    }

    @Test
    void returnsTheSameLoanForARepeatAndRefusesADifferentBody() {
        UUID customer = UUID.randomUUID();
        var first = apply(customer, "50000.00", "once");
        customerAnswers(aResponse().withStatus(500));

        // Written differently, and with customer-service now down: still the same application.
        var replay = apply(Tokens.user(customer.toString()), "once", """
                { "purpose":"Festival stock", "termMonths":6, "amount":50000 }""");

        assertThat(replay.getStatus()).isEqualTo(201);
        assertThat(body(replay)).isEqualTo(body(first));
        assertThat(loans(customer)).isEqualTo(1);
        assertThat(disbursementCalls()).isEqualTo(1);
        for (String other : List.of(application("50000.01", "6", "Festival stock"),
                application("50000.00", "7", "Festival stock"), application("50000.00", "6", "Something else"))) {
            assertProblem(apply(Tokens.user(customer.toString()), "once", other), 422, "IDEMPOTENCY_KEY_REUSED");
        }
        // Keys are per customer.
        kycIs("VERIFIED");
        assertThat(loanId(apply(UUID.randomUUID(), "50000.00", "once"))).isNotEqualTo(loanId(first));
    }

    @Test
    void refusesASecondActiveLoanButNotOneAfterARejection() {
        UUID customer = UUID.randomUUID();
        assertThat(text(apply(customer, "1.00", "too-small"))).contains("REJECTED");
        assertThat(text(apply(customer, "50000.00", "first"))).contains("DISBURSED");

        var second = apply(customer, "6000.00", "second");

        assertThat(body(second).get("status").asString()).isEqualTo("REJECTED");
        assertThat(text(second)).contains("\"decisionReasons\":[\"EXISTING_ACTIVE_LOAN\"]");
        assertThat(disbursementCalls()).isEqualTo(1);
    }

    @Test
    void approvesExactlyOneOfParallelApplications() throws Exception {
        for (int round = 0; round < 3; round++) {
            UUID customer = UUID.randomUUID();

            List<MockHttpServletResponse> responses =
                    concurrently(8, i -> () -> apply(customer, "50000.00", "parallel-" + i));

            assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsOnly(201);
            assertThat(responses).filteredOn(r -> body(r).get("decision").asString().equals("APPROVED")).hasSize(1);
            assertThat(responses).filteredOn(r -> body(r).get("decision").asString().equals("REJECTED")).hasSize(7)
                    .allSatisfy(r -> assertThat(text(r)).contains("[\"EXISTING_ACTIVE_LOAN\"]"));
            assertThat(loans(customer)).isEqualTo(8);
        }
        assertThat(disbursementCalls()).isEqualTo(3);
    }

    @Test
    void storesOneLoanWhenTheSameApplicationArrivesInParallel() throws Exception {
        for (int round = 0; round < 3; round++) {
            UUID customer = UUID.randomUUID();

            List<MockHttpServletResponse> responses =
                    concurrently(8, i -> () -> apply(customer, "50000.00", "same"));

            assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsOnly(201);
            assertThat(responses).extracting(r -> body(r).get("loanId").asString()).containsOnly(
                    body(responses.getFirst()).get("loanId").asString());
            assertThat(loans(customer)).isEqualTo(1);
        }
        assertThat(disbursementCalls()).isEqualTo(3);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "0|6|p", "10000000.01|6|p", "1.001|6|p", "\"x\"|6|p", "null|6|p",
            "50000|0|p", "50000|25|p", "50000|6.5|p", "50000|null|p",
            "50000|6|''", "50000|6|'   '", "50000|6|\\u0000", "50000|6|\\ud800"})
    void rejectsAnInvalidApplication(String amount, String term, String purpose) {
        UUID customer = UUID.randomUUID();

        assertProblem(apply(Tokens.user(customer.toString()), "k", application(amount, term, purpose)),
                400, "VALIDATION_FAILED");

        assertThat(loans(customer)).isZero();
        assertThat(CUSTOMERS.getAllServeEvents()).isEmpty();
    }

    @Test
    void rejectsAMalformedRequest() {
        String token = Tokens.user(UUID.randomUUID().toString());
        String body = application("50000", "6", "p");

        assertProblem(apply(token, null, body), 400, "IDEMPOTENCY_KEY_REQUIRED");
        assertProblem(apply(token, " ", body), 400, "VALIDATION_FAILED");
        assertProblem(apply(token, "k".repeat(101), body), 400, "VALIDATION_FAILED");
        assertProblem(apply(token, "k", body.replace("}", ",\"extra\":1}")), 400, "VALIDATION_FAILED");
        assertProblem(apply(token, "k", application("50000", "6", "n".repeat(201))), 400, "VALIDATION_FAILED");
        assertProblem(apply(token, "k", "nonsense"), 400, "VALIDATION_FAILED");
        // 200 characters as the database counts them, though 400 in Java
        assertThat(apply(token, "k".repeat(100), application("50000", "24", "😀".repeat(200))).getStatus())
                .isEqualTo(201);
    }

    @Test
    void showsLoansOnlyToTheirOwnerNewestFirst() {
        UUID me = UUID.randomUUID();
        UUID oldest = loanId(apply(me, "1.00", "a"));
        UUID middle = loanId(apply(me, "2.00", "b"));
        UUID newest = loanId(apply(me, "50000.00", "c"));

        JsonNode first = body(get("/api/v1/loans?size=2", me));
        assertThat(first.get("content").valueStream().map(l -> l.get("loanId").asString()))
                .containsExactly(newest.toString(), middle.toString());
        assertThat(first.get("totalElements").asInt()).isEqualTo(3);
        assertThat(body(get("/api/v1/loans?size=2&page=1", me)).get("content").get(0).get("loanId").asString())
                .isEqualTo(oldest.toString());
        assertThat(body(get("/api/v1/loans/" + newest, me)).get("status").asString()).isEqualTo("DISBURSED");

        UUID other = UUID.randomUUID();
        assertProblem(get("/api/v1/loans/" + newest, other), 403, "FORBIDDEN");
        assertThat(body(get("/api/v1/loans", other)).get("content")).isEmpty();
        assertProblem(get("/api/v1/loans/" + UUID.randomUUID(), me), 404, "NOT_FOUND");
        assertProblem(get("/api/v1/loans/nonsense", me), 400, "VALIDATION_FAILED");
        assertProblem(get("/api/v1/loans?size=101", me), 400, "VALIDATION_FAILED");
    }

    @Test
    void acceptsUserTokensOnly() {
        String service = Tokens.service("loan-service", "payments:disburse");

        assertProblem(apply(service, "k", application("50000", "6", "p")), 401, "UNAUTHENTICATED");
        assertProblem(apply((String) null, "k", application("50000", "6", "p")), 401, "UNAUTHENTICATED");
        assertProblem(send(MockMvcRequestBuilders.get("/api/v1/loans"), service), 401, "UNAUTHENTICATED");
        assertThat(send(MockMvcRequestBuilders.get("/actuator/health"), null).getStatus()).isEqualTo(200);
    }
}
