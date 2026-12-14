package lk.apexbank.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import lk.apexbank.payment.support.IntegrationTest;
import lk.apexbank.payment.support.Tokens;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;

class PaymentIT extends IntegrationTest {

    @Autowired
    private DataSource dataSource;

    @Test
    void movesMoneyWithOneDebitAndOneCredit() {
        UUID a = fundedCustomer("50000.00");
        UUID b = customerWithWallet();

        var response = post("/api/v1/payments", Tokens.user(a.toString()), "k-1",
                paymentBody(b, "10000.00", "Shared rent"));

        assertThat(response.getStatus()).isEqualTo(201);
        JsonNode payment = body(response);
        UUID paymentId = UUID.fromString(payment.get("paymentId").asString());
        assertThat(response.getHeader("Location")).isEqualTo("/api/v1/payments/" + paymentId);
        assertThat(payment.get("senderCustomerId").asString()).isEqualTo(a.toString());
        assertThat(payment.get("recipientCustomerId").asString()).isEqualTo(b.toString());
        assertThat(payment.get("status").asString()).isEqualTo("COMPLETED");
        assertThat(text(response)).contains("\"amount\":10000.00", "\"currency\":\"LKR\"", "Shared rent");
        assertThat(balance(a)).isEqualByComparingTo("40000.00");
        assertThat(balance(b)).isEqualByComparingTo("10000.00");
        assertThat(jdbc.queryForList(
                "select direction || ' ' || amount from ledger_entry where transaction_id = ? order by direction",
                String.class, paymentId)).containsExactly("CREDIT 10000.00", "DEBIT 10000.00");
        assertThat(jdbc.queryForObject("select note from ledger_transaction where id = ?", String.class, paymentId))
                .isEqualTo("Shared rent");

        JsonNode history = body(get("/api/v1/wallets/me/transactions?size=1", a));
        assertThat(history.get("totalElements").asInt()).isEqualTo(2);
        assertThat(history.get("totalPages").asInt()).isEqualTo(2);
        JsonNode newest = history.get("content").get(0);
        assertThat(newest.get("transactionId").asString()).isEqualTo(paymentId.toString());
        assertThat(newest.get("referenceId").asString()).isEqualTo(paymentId.toString());
        assertThat(newest.get("type").asString()).isEqualTo("TRANSFER");
        assertThat(newest.get("direction").asString()).isEqualTo("DEBIT");
        JsonNode oldest = body(get("/api/v1/wallets/me/transactions?size=1&page=1", a)).get("content").get(0);
        assertThat(oldest.get("type").asString()).isEqualTo("DISBURSEMENT");
        assertThat(oldest.get("direction").asString()).isEqualTo("CREDIT");
        assertThat(body(get("/api/v1/wallets/me/transactions", b)).get("content").get(0).get("direction").asString())
                .isEqualTo("CREDIT");
    }

    @Test
    void paysOnceHoweverOftenTheRequestIsRepeated() {
        UUID a = fundedCustomer("5000.00");
        UUID b = customerWithWallet();
        var first = pay(a, b, "1000.00", "replay");

        // The same request written differently is still the same request.
        var replay = post("/api/v1/payments", Tokens.user(a.toString()), "replay", """
                { "currency":"LKR", "amount":1000, "recipientCustomerId":"%s" }"""
                .formatted(b.toString().toUpperCase()));

        assertThat(replay.getStatus()).isEqualTo(first.getStatus()).isEqualTo(201);
        assertThat(text(replay)).isEqualTo(text(first));
        assertThat(replay.getHeader("Location")).isEqualTo(first.getHeader("Location"));
        assertThat(transfersFrom(a)).isEqualTo(1);
        assertThat(balance(a)).isEqualByComparingTo("4000.00");
    }

    @Test
    void refusesAKeyUsedForADifferentBody() {
        UUID a = fundedCustomer("5000.00");
        UUID b = customerWithWallet();
        assertThat(pay(a, b, "1000.00", "reuse").getStatus()).isEqualTo(201);

        assertProblem(pay(a, b, "1000.01", "reuse"), 422, "IDEMPOTENCY_KEY_REUSED");
        assertProblem(pay(a, customerWithWallet(), "1000.00", "reuse"), 422, "IDEMPOTENCY_KEY_REUSED");
        assertProblem(post("/api/v1/payments", Tokens.user(a.toString()), "reuse",
                paymentBody(b, "1000.00", "added")), 422, "IDEMPOTENCY_KEY_REUSED");

        assertThat(balance(a)).isEqualByComparingTo("4000.00");
    }

    @Test
    void scopesAKeyToItsCaller() {
        UUID a = fundedCustomer("100.00");
        UUID b = fundedCustomer("100.00");

        assertThat(pay(a, b, "10.00", "shared-key").getStatus()).isEqualTo(201);
        assertThat(pay(b, a, "20.00", "shared-key").getStatus()).isEqualTo(201);

        assertThat(balance(a)).isEqualByComparingTo("110.00");
    }

    @Test
    void leavesNothingBehindWhenAPaymentIsRefusedSoTheKeyCanBeUsedAgain() {
        UUID a = customerWithWallet();
        UUID b = customerWithWallet();
        assertProblem(pay(a, b, "50.00", "later"), 422, "INSUFFICIENT_FUNDS");
        assertThat(jdbc.queryForObject("select count(*) from idempotency_record where caller_id = ?",
                Integer.class, a)).isZero();
        UUID loan = UUID.randomUUID();
        disburse(loan, a, "80.00", "loan-" + loan);

        assertThat(pay(a, b, "50.00", "later").getStatus()).isEqualTo(201);
    }

    @Test
    void appliesTheTransferRules() {
        UUID a = fundedCustomer("100.00");
        UUID b = customerWithWallet();

        assertProblem(pay(a, a, "1.00", "r1"), 422, "SELF_TRANSFER");
        assertProblem(pay(a, UUID.randomUUID(), "1.00", "r2"), 422, "RECIPIENT_NOT_FOUND");
        assertProblem(pay(a, b, "100.01", "r3"), 422, "INSUFFICIENT_FUNDS");
        // A sender who never opened a wallet has nothing to send.
        assertProblem(pay(UUID.randomUUID(), b, "1.00", "r4"), 422, "INSUFFICIENT_FUNDS");
        assertThat(pay(a, b, "100.00", "r5").getStatus()).isEqualTo(201);
        assertThat(balance(a)).isEqualByComparingTo("0.00");
    }

    @Test
    void acceptsExactlyTheSmallestAndLargestTransfer() {
        UUID a = fundedCustomer("200000.01");
        UUID b = customerWithWallet();

        assertThat(pay(a, b, "200000.00", "max").getStatus()).isEqualTo(201);
        assertThat(pay(a, b, "0.01", "min").getStatus()).isEqualTo(201);

        assertThat(balance(a)).isEqualByComparingTo("0.00");
        assertThat(balance(b)).isEqualByComparingTo("200000.01");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.009", "-1", "200000.01", "1.001", "1e9", "null", "\"ten\""})
    void rejectsAnAmountOutsideTheSchema(String amount) {
        assertProblem(pay(UUID.randomUUID(), UUID.randomUUID(), amount, "bad"), 400, "VALIDATION_FAILED");
    }

    @Test
    void rejectsMalformedRequests() {
        UUID a = fundedCustomer("100.00");
        UUID b = customerWithWallet();
        String token = Tokens.user(a.toString());
        String body = paymentBody(b, "1.00", null);

        assertProblem(post("/api/v1/payments", token, null, body), 400, "IDEMPOTENCY_KEY_REQUIRED");
        assertProblem(post("/api/v1/payments", token, " ", body), 400, "VALIDATION_FAILED");
        assertProblem(post("/api/v1/payments", token, "k".repeat(101), body), 400, "VALIDATION_FAILED");
        for (String bad : List.of(body.replace("LKR", "USD"), body.replace("}", ",\"extra\":1}"),
                paymentBody(b, "1.00", "n".repeat(141)), paymentBody(b, "1.00", "\\u0000"),
                paymentBody(b, "1.00", "\\ud800"), "{}", "not json")) {
            assertProblem(post("/api/v1/payments", token, "m", bad), 400, "VALIDATION_FAILED");
        }
        assertThat(transfersFrom(a)).isZero();

        // 140 characters as the database counts them, though 280 in Java
        assertThat(post("/api/v1/payments", token, "k".repeat(100), paymentBody(b, "1.00", "😀".repeat(140)))
                .getStatus()).isEqualTo(201);
    }

    @Test
    void showsAPaymentOnlyToItsSenderAndRecipient() {
        UUID a = fundedCustomer("100.00");
        UUID b = customerWithWallet();
        var created = pay(a, b, "25.00", "read");
        String path = created.getHeader("Location");

        for (UUID party : List.of(a, b)) {
            var response = get(path, party);
            assertThat(response.getStatus()).isEqualTo(200);
            assertThat(body(response)).isEqualTo(body(created));
        }
        assertProblem(get(path, customerWithWallet()), 403, "FORBIDDEN");
        assertProblem(get(path, UUID.randomUUID()), 403, "FORBIDDEN");
        assertProblem(get("/api/v1/payments/" + UUID.randomUUID(), a), 404, "NOT_FOUND");
        assertProblem(get("/api/v1/payments/not-a-uuid", a), 400, "VALIDATION_FAILED");
        String disbursement = jdbc.queryForObject("""
                select t.id::text from ledger_transaction t join ledger_entry e on e.transaction_id = t.id
                join wallet w on w.id = e.wallet_id where w.customer_id = ? and t.type = 'DISBURSEMENT'""",
                String.class, a);
        assertProblem(get("/api/v1/payments/" + disbursement, a), 404, "NOT_FOUND");
    }

    @Test
    void neverOverdrawsUnderParallelTransfers() throws Exception {
        UUID a = fundedCustomer("10000.00");
        UUID b = customerWithWallet();

        List<MockHttpServletResponse> responses =
                concurrently(20, i -> () -> pay(a, b, "1000.00", "parallel-" + i));

        assertThat(responses).filteredOn(r -> r.getStatus() == 201).hasSize(10);
        assertThat(responses).filteredOn(r -> r.getStatus() != 201).hasSize(10)
                .allSatisfy(r -> assertProblem(r, 422, "INSUFFICIENT_FUNDS"));
        assertThat(balance(a)).isEqualByComparingTo("0.00");
        assertThat(balance(b)).isEqualByComparingTo("10000.00");
        assertThat(transfersFrom(a)).isEqualTo(10);
    }

    @Test
    void paysOnceWhenTheSameRequestArrivesInParallel() throws Exception {
        UUID a = fundedCustomer("1000.00");
        UUID b = customerWithWallet();

        List<MockHttpServletResponse> responses = concurrently(10, i -> () -> pay(a, b, "100.00", "same"));

        assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsOnly(201);
        assertThat(responses.stream().map(IntegrationTest::text).distinct()).hasSize(1);
        assertThat(transfersFrom(a)).isEqualTo(1);
        assertThat(balance(a)).isEqualByComparingTo("900.00");
    }

    @Test
    void doesNotDeadlockWhenTwoCustomersPayEachOther() throws Exception {
        UUID a = fundedCustomer("1000.00");
        UUID b = fundedCustomer("1000.00");

        List<MockHttpServletResponse> responses = concurrently(20,
                i -> () -> pay(i % 2 == 0 ? a : b, i % 2 == 0 ? b : a, "10.00", "cross-" + i));

        assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsOnly(201);
        assertThat(balance(a)).isEqualByComparingTo("1000.00");
        assertThat(balance(b)).isEqualByComparingTo("1000.00");
    }

    @Test
    void answersConflictWhenAWalletStaysLocked() throws SQLException {
        UUID a = fundedCustomer("100.00");
        UUID b = customerWithWallet();

        try (Connection other = dataSource.getConnection()) {
            other.setAutoCommit(false);
            try (PreparedStatement lock = other.prepareStatement(
                    "select 1 from wallet where customer_id = ? for update")) {
                lock.setObject(1, b);
                lock.executeQuery();
                long started = System.nanoTime();

                assertProblem(pay(a, b, "10.00", "locked"), 409, "CONFLICT");

                assertThat(Duration.ofNanos(System.nanoTime() - started))
                        .isBetween(Duration.ofMillis(1900), Duration.ofSeconds(10));
            } finally {
                other.rollback();
            }
        }
        // Nothing was kept, so the same request can simply be sent again.
        assertThat(pay(a, b, "10.00", "locked").getStatus()).isEqualTo(201);
        assertThat(balance(a)).isEqualByComparingTo("90.00");
    }

    @Test
    void createsOneEmptyWalletOnFirstUseEvenInParallel() throws Exception {
        UUID customer = UUID.randomUUID();
        assertThat(body(get("/api/v1/wallets/me/transactions", customer)).get("content")).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from wallet where customer_id = ?", Integer.class,
                customer)).isZero();

        List<MockHttpServletResponse> responses =
                concurrently(8, i -> () -> get("/api/v1/wallets/me", customer));

        assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsOnly(200);
        assertThat(responses.stream().map(IntegrationTest::text).distinct()).hasSize(1);
        assertThat(text(responses.getFirst())).contains("\"balance\":0.00", customer.toString(), "\"currency\":\"LKR\"");
    }

    @Test
    void acceptsUserTokensOnlyOnThePublicApi() {
        assertProblem(send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/api/v1/wallets/me"), loanService()), 401, "UNAUTHENTICATED");
        assertProblem(post("/api/v1/payments", loanService(), "svc",
                paymentBody(UUID.randomUUID(), "1.00", null)), 401, "UNAUTHENTICATED");
        assertProblem(post("/api/v1/payments", null, "anon",
                paymentBody(UUID.randomUUID(), "1.00", null)), 401, "UNAUTHENTICATED");
    }

    @Test
    void reportsHealthWithoutAuthentication() {
        assertThat(send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/actuator/health"), null).getStatus()).isEqualTo(200);
    }
}
