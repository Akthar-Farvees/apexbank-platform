package lk.apexbank.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import lk.apexbank.payment.support.IntegrationTest;
import lk.apexbank.payment.support.Tokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;

class DisbursementIT extends IntegrationTest {

    private static final String PATH = "/internal/v1/disbursements";

    @Autowired
    private DataSource dataSource;

    @Test
    void paysALoanFromThePoolIntoANewWallet() {
        UUID customer = UUID.randomUUID();
        UUID loan = UUID.randomUUID();
        BigDecimal pool = pool();

        var response = post(PATH, Tokens.user(customer.toString()), "loan-" + loan,
                disbursementBody(loan, customer, "50000.00"));

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(response.getHeader("Location")).isNull();
        JsonNode disbursement = body(response);
        assertThat(disbursement.get("loanId").asString()).isEqualTo(loan.toString());
        assertThat(disbursement.get("customerId").asString()).isEqualTo(customer.toString());
        assertThat(disbursement.get("status").asString()).isEqualTo("COMPLETED");
        assertThat(balance(customer)).isEqualByComparingTo("50000.00");
        assertThat(pool()).isEqualByComparingTo(pool.subtract(new BigDecimal("50000.00")));
        JsonNode entry = body(get("/api/v1/wallets/me/transactions", customer)).get("content").get(0);
        assertThat(entry.get("referenceId").asString()).isEqualTo(loan.toString());
        assertThat(entry.get("transactionId")).isEqualTo(disbursement.get("disbursementId"));
    }

    @Test
    void paysALoanOnceEvenAfterTheIdempotencyRecordIsPurged() {
        UUID customer = UUID.randomUUID();
        UUID loan = UUID.randomUUID();
        var first = post(PATH, Tokens.user(customer.toString()), "loan-" + loan,
                disbursementBody(loan, customer, "7000.00"));

        // loan-service retries with its own token: the record is the customer's, not the caller's.
        var retry = disburse(loan, customer, "7000.00", "loan-" + loan);
        assertThat(jdbc.update("delete from idempotency_record where caller_id = ?", customer)).isEqualTo(1);
        var afterPurge = disburse(loan, customer, "7000.00", "loan-" + loan);
        var otherKey = disburse(loan, customer, "7000", "another-key");

        assertThat(List.of(retry, afterPurge, otherKey)).allSatisfy(response -> {
            assertThat(response.getStatus()).isEqualTo(201);
            assertThat(text(response)).isEqualTo(text(first));
        });
        assertThat(balance(customer)).isEqualByComparingTo("7000.00");
    }

    @Test
    void refusesADifferentPaymentOfTheSameLoanWithoutRevealingTheFirst() {
        UUID customer = fundedCustomer("1.00");
        UUID loan = UUID.randomUUID();
        disburse(loan, customer, "7000.00", "loan-" + loan);
        UUID other = UUID.randomUUID();

        for (var response : List.of(
                disburse(loan, customer, "7000.01", "loan-" + loan),
                disburse(loan, customer, "7000.01", "new-key"),
                disburse(loan, other, "7000.00", "loan-" + loan),
                post(PATH, Tokens.user(other.toString()), "mine", disbursementBody(loan, other, "7000.00")))) {
            assertProblem(response, 422, "IDEMPOTENCY_KEY_REUSED");
            assertThat(text(response)).doesNotContain(customer.toString(), "7000.00");
        }
        // The same key for another loan
        assertProblem(disburse(UUID.randomUUID(), customer, "7000.00", "loan-" + loan), 422,
                "IDEMPOTENCY_KEY_REUSED");
        assertThat(balance(customer)).isEqualByComparingTo("7001.00");
    }

    @Test
    void paysOnceWhenIdenticalRequestsArriveInParallel() throws Exception {
        UUID customer = UUID.randomUUID();
        UUID loan = UUID.randomUUID();

        List<MockHttpServletResponse> responses =
                concurrently(10, i -> () -> disburse(loan, customer, "900.00", "loan-" + loan));

        assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsOnly(201);
        assertThat(responses.stream().map(IntegrationTest::text).distinct()).hasSize(1);
        assertThat(balance(customer)).isEqualByComparingTo("900.00");
    }

    @Test
    void returnsTheWinnersResultWhenTheUniqueIndexRefusesASecondPayment() throws Exception {
        UUID customer = UUID.randomUUID();
        UUID loan = UUID.randomUUID();

        try (Connection other = dataSource.getConnection();
                var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            other.setAutoCommit(false);
            // Holding the pool keeps the first request open while the second reaches the index.
            try (Statement lock = other.createStatement()) {
                lock.execute("select 1 from wallet where type = 'SYSTEM' for update");
            }
            var first = executor.submit(() -> disburse(loan, customer, "300.00", "key-a"));
            awaitBlockedSessions(1);
            var second = executor.submit(() -> disburse(loan, customer, "300.00", "key-b"));
            awaitBlockedSessions(2);
            other.rollback();

            var winner = first.get(10, TimeUnit.SECONDS);
            var loser = second.get(10, TimeUnit.SECONDS);
            assertThat(winner.getStatus()).isEqualTo(201);
            assertThat(loser.getStatus()).isEqualTo(201);
            assertThat(text(loser)).isEqualTo(text(winner));
        }
        assertThat(balance(customer)).isEqualByComparingTo("300.00");
        assertThat(jdbc.queryForObject("select count(*) from ledger_transaction where reference_id = ?",
                Integer.class, loan)).isEqualTo(1);
    }

    @Test
    void refusesWhatThePoolCannotCover() {
        UUID customer = UUID.randomUUID();
        UUID loan = UUID.randomUUID();

        assertProblem(disburse(loan, customer, "200000000.00", "big"), 422, "INSUFFICIENT_FUNDS");

        assertThat(jdbc.queryForObject("select count(*) from ledger_transaction where reference_id = ?",
                Integer.class, loan)).isZero();
        assertThat(disburse(loan, customer, "1.00", "big").getStatus()).isEqualTo(201);
    }

    @Test
    void allowsOnlyTheCustomerOrAServiceWithTheScope() {
        UUID me = UUID.randomUUID();
        UUID someoneElse = UUID.randomUUID();
        String body = disbursementBody(UUID.randomUUID(), someoneElse, "1.00");
        String mine = disbursementBody(UUID.randomUUID(), me, "1.00");

        assertProblem(post(PATH, Tokens.user(me.toString()), "k", body), 403, "FORBIDDEN");
        // A user token claiming the scope is refused, for another customer and even for itself.
        String scopedUser = Tokens.token(me.toString(),
                claims -> claims.claim("scope", List.of("payments:disburse")));
        assertProblem(post(PATH, scopedUser, "k", body), 403, "FORBIDDEN");
        assertProblem(post(PATH, scopedUser, "k", mine), 403, "FORBIDDEN");
        assertProblem(post(PATH, Tokens.service("payment-service", "notifications:send"), "k", body),
                403, "FORBIDDEN");
        assertProblem(post(PATH, Tokens.service("loan-service"), "k", body), 403, "FORBIDDEN");
        assertProblem(post(PATH, null, "k", body), 401, "UNAUTHENTICATED");
        assertProblem(post("/internal/v1/other", loanService(), "k", body), 403, "FORBIDDEN");
        assertThat(jdbc.queryForObject("select count(*) from wallet where customer_id in (?, ?)", Integer.class,
                me, someoneElse)).isZero();
    }

    @Test
    void validatesTheRequest() {
        String body = disbursementBody(UUID.randomUUID(), UUID.randomUUID(), "1.00");

        assertProblem(post(PATH, loanService(), null, body), 400, "IDEMPOTENCY_KEY_REQUIRED");
        for (String bad : List.of(body.replace("1.00", "0"), body.replace("1.00", "1.001"),
                body.replace("LKR", "USD"), body.replace("}", ",\"note\":\"x\"}"), "{}")) {
            assertProblem(post(PATH, loanService(), "v", bad), 400, "VALIDATION_FAILED");
        }
    }

    private BigDecimal pool() {
        return jdbc.queryForObject("select balance from wallet where type = 'SYSTEM'", BigDecimal.class);
    }

    private void awaitBlockedSessions(int expected) {
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofMillis(1500))
                .pollInterval(java.time.Duration.ofMillis(20))
                .until(() -> jdbc.queryForObject(
                        "select count(*) from pg_stat_activity where wait_event_type = 'Lock'", Integer.class)
                        >= expected);
    }
}
