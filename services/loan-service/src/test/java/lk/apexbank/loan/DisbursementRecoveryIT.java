package lk.apexbank.loan;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.http.Fault;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.sql.DataSource;
import lk.apexbank.loan.config.LoanProperties;
import lk.apexbank.loan.domain.DisbursementRetryJob;
import lk.apexbank.loan.domain.Disbursements;
import lk.apexbank.loan.persistence.LoanRepository;
import lk.apexbank.loan.support.IntegrationTest;
import lk.apexbank.loan.support.Tokens;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.PlatformTransactionManager;

/** What happens when payment-service does not say 201, and how the job finishes the work. */
@ExtendWith(OutputCaptureExtension.class)
class DisbursementRecoveryIT extends IntegrationTest {

    @Autowired
    private DisbursementRetryJob job;

    @Autowired
    private LoanRepository repository;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private Disbursements disbursements;

    @Autowired
    private LoanProperties properties;

    @Autowired
    private PlatformTransactionManager transactionManager;

    static List<Object[]> failures() {
        return List.of(
                new Object[] {"busy wallet", aResponse().withStatus(409), 3},
                new Object[] {"server error", aResponse().withStatus(500), 3},
                new Object[] {"unavailable", aResponse().withStatus(503), 3},
                // Too slow to try again within the request
                new Object[] {"timeout", aResponse().withStatus(201).withFixedDelay(3000), 1},
                new Object[] {"connection reset", aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER), 3},
                new Object[] {"refused", aResponse().withStatus(422), 1},
                new Object[] {"forbidden", aResponse().withStatus(403), 1},
                // Success without a 201 is not proof of payment.
                new Object[] {"accepted only", aResponse().withStatus(202), 1},
                new Object[] {"plain ok", okJson("{}"), 1});
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("failures")
    void leavesTheLoanPendingUnlessPaymentAnswers201(String name, ResponseDefinitionBuilder answer, int attempts) {
        paymentAnswers(answer);

        var response = apply(UUID.randomUUID(), "50000.00", "k");

        UUID loanId = loanId(response);
        assertThat(body(response).get("status").asString()).isEqualTo("DISBURSEMENT_PENDING");
        assertThat(body(response).get("decision").asString()).isEqualTo("APPROVED");
        assertThat(status(loanId)).isEqualTo("DISBURSEMENT_PENDING");
        // Every attempt carries the same key, so none of them can pay twice.
        assertThat(disbursementsOf(loanId)).hasSize(attempts)
                .allSatisfy(r -> assertThat(r.getHeader("Idempotency-Key")).isEqualTo("loan-" + loanId));
    }

    @Test
    void reportsARefusalWithItsErrorCodeAsAnError(CapturedOutput output) {
        paymentAnswers(aResponse().withStatus(422).withHeader("Content-Type", "application/problem+json")
                .withBody("{\"status\":422,\"errorCode\":\"INSUFFICIENT_FUNDS\",\"detail\":\"no\"}"));

        UUID loanId = loanId(apply(UUID.randomUUID(), "50000.00", "k"));

        assertThat(output.getAll().lines().filter(line -> line.contains("Disbursement refused")))
                .singleElement().asString()
                .contains("ERROR", "status=422", "errorCode=INSUFFICIENT_FUNDS",
                        "loanId=****" + loanId.toString().substring(32))
                .doesNotContain("50000", loanId.toString());
    }

    @Test
    void paysOnceAfterPaymentServiceRecovers() {
        paymentAnswers(aResponse().withStatus(503));
        String userToken = Tokens.user(UUID.randomUUID().toString());
        var response = apply(userToken, "k", application("50000.00", "6", "p"));
        UUID loanId = loanId(response);
        PAYMENTS.resetRequests();
        paymentAnswers(aResponse().withStatus(201));

        job.run();
        job.run();

        assertThat(status(loanId)).isEqualTo("DISBURSED");
        assertThat(disbursementsOf(loanId)).singleElement().satisfies(request -> {
            assertThat(request.getHeader("Authorization")).isEqualTo("Bearer " + Tokens.SERVICE_TOKEN);
            assertThat(request.getHeader("Idempotency-Key")).isEqualTo("loan-" + loanId);
            // The job's own correlation ID, not the request's
            assertThat(request.getHeader("X-Correlation-Id")).isNotBlank()
                    .isNotEqualTo(response.getHeader("X-Correlation-Id"));
        });
    }

    @Test
    void givesEachRunItsOwnCorrelationId() {
        paymentAnswers(aResponse().withStatus(422));
        UUID loanId = loan("DISBURSEMENT_PENDING", 0);

        job.run();
        job.run();

        assertThat(disbursementsOf(loanId)).extracting(r -> r.getHeader("X-Correlation-Id"))
                .hasSize(2).doesNotHaveDuplicates();
    }

    @Test
    void picksUpAnApprovedLoanOnlyOnceItIsStale() {
        UUID stale = loan("APPROVED", 61);
        UUID fresh = loan("APPROVED", 30);
        UUID pending = loan("DISBURSEMENT_PENDING", 0);
        UUID rejected = loan("REJECTED", 600);
        UUID disbursed = loan("DISBURSED", 600);

        job.run();

        assertThat(status(stale)).isEqualTo("DISBURSED");
        assertThat(status(pending)).isEqualTo("DISBURSED");
        assertThat(status(fresh)).isEqualTo("APPROVED");
        assertThat(disbursementsOf(stale)).hasSize(1);
        assertThat(disbursementsOf(pending)).hasSize(1);
        for (UUID untouched : List.of(fresh, rejected, disbursed)) {
            assertThat(disbursementsOf(untouched)).isEmpty();
        }
    }

    @Test
    void clearsALargeBacklogInOneRun() {
        List<UUID> backlog = pending(25);

        job.run();

        assertThat(backlog).allSatisfy(id -> assertThat(status(id)).isEqualTo("DISBURSED"));
        assertThat(disbursementCalls()).isEqualTo(25);
    }

    @Test
    void triesEachFailingLoanOnlyOnceInARun() {
        paymentAnswers(aResponse().withStatus(422));
        List<UUID> backlog = pending(25);

        job.run();

        assertThat(backlog).allSatisfy(id -> assertThat(disbursementsOf(id)).hasSize(1));
    }

    @Test
    void stopsAtItsTimeBudgetAndStartsWithTheUntriedNextTime() {
        paymentAnswers(aResponse().withStatus(422).withFixedDelay(200));
        List<UUID> backlog = pending(8);
        DisbursementRetryJob hurried = jobWithTimeBudget(Duration.ofMillis(500));

        hurried.run();
        int first = disbursementCalls();
        assertThat(first).isBetween(1, 3);

        hurried.run();
        // Nothing is tried a second time while others still wait.
        assertThat(disbursementCalls()).isGreaterThan(first);
        assertThat(backlog).allSatisfy(id -> assertThat(disbursementsOf(id)).hasSizeLessThanOrEqualTo(1));
    }

    @Test
    void locksAndCommitsOneLoanAtATime() throws Exception {
        paymentAnswers(aResponse().withStatus(201).withFixedDelay(500));
        pending(3);

        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<?> run = executor.submit(job::run);
            await().atMost(Duration.ofSeconds(5)).until(() -> disbursementCalls() == 2);
            // While the second loan is being paid: the first is committed, and only the second is locked.
            assertThat(jdbc.queryForObject("select count(*) from loan where status = 'DISBURSED'", Integer.class))
                    .isEqualTo(1);
            assertThat(jdbc.queryForList("select id from loan for update skip locked")).hasSize(2);
            run.get();
        }
    }

    @Test
    void neverWorksTheSameLoanFromTwoInstances() throws Exception {
        paymentAnswers(aResponse().withStatus(201).withFixedDelay(100));
        List<UUID> backlog = pending(30);

        concurrently(3, i -> () -> {
            job.run();
            return true;
        });

        assertThat(backlog).allSatisfy(id -> assertThat(disbursementsOf(id)).hasSize(1));
    }

    @Test
    void passesOverALoanSomeoneElseHasLocked() throws SQLException {
        UUID locked = loan("DISBURSEMENT_PENDING", 0);
        UUID free = loan("DISBURSEMENT_PENDING", 0);

        try (Connection other = dataSource.getConnection()) {
            other.setAutoCommit(false);
            try (PreparedStatement lock = other.prepareStatement("select 1 from loan where id = ? for update")) {
                lock.setObject(1, locked);
                lock.executeQuery();

                job.run();
            } finally {
                other.rollback();
            }
        }

        assertThat(status(free)).isEqualTo("DISBURSED");
        assertThat(status(locked)).isEqualTo("DISBURSEMENT_PENDING");
        assertThat(disbursementsOf(locked)).isEmpty();
    }

    @Test
    void neverTakesBackADisbursedLoan() {
        UUID id = loan("DISBURSED", 0);

        assertThat(repository.recordAttempt(id, "DISBURSEMENT_PENDING", Instant.now())).isZero();

        assertThat(status(id)).isEqualTo("DISBURSED");
    }

    @Test
    void stopsCallingAPaymentServiceThatKeepsFailing() {
        paymentAnswers(aResponse().withStatus(500));
        pending(10);

        job.run();

        assertThat(paymentCalls.state()).isEqualTo(CircuitBreaker.State.OPEN);
        int calls = disbursementCalls();
        assertThat(calls).isLessThan(30);
        var response = apply(UUID.randomUUID(), "50000.00", "k");
        assertThat(body(response).get("status").asString()).isEqualTo("DISBURSEMENT_PENDING");
        assertThat(disbursementCalls()).isEqualTo(calls);
    }

    private DisbursementRetryJob jobWithTimeBudget(Duration budget) {
        var usual = properties.disbursement();
        return new DisbursementRetryJob(repository, disbursements,
                new LoanProperties(properties.minAmount(), properties.maxAmount(), properties.monthlyInterestRate(),
                        properties.minTermMonths(), properties.maxTermMonths(),
                        new LoanProperties.Disbursement(usual.retryInterval(), usual.approvedStaleAfter(), budget),
                        properties.calls(), properties.notifications()),
                transactionManager);
    }

    private List<UUID> pending(int count) {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            ids.add(loan("DISBURSEMENT_PENDING", 0));
        }
        return ids;
    }

    /** A stored loan of a new customer, last touched that long ago. */
    private UUID loan(String status, int secondsAgo) {
        UUID id = UUID.randomUUID();
        var then = Instant.now().minusSeconds(secondsAgo).atOffset(ZoneOffset.UTC);
        boolean rejected = status.equals("REJECTED");
        jdbc.update("""
                insert into loan (id, customer_id, amount, term_months, purpose, interest_rate_monthly,
                    total_repayable, monthly_installment, status, decision_reasons, idempotency_key, request_hash,
                    created_at, updated_at, version)
                values (?, ?, 50000.00, 6, 'p', 0.015, 54500.00, 9083.33, ?, ?, ?, 'h', ?, ?, 0)""",
                id, UUID.randomUUID(), status, rejected ? "KYC_NOT_VERIFIED" : "", id.toString(), then, then);
        return id;
    }
}
