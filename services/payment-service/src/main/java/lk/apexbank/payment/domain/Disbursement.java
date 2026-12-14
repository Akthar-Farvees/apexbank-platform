package lk.apexbank.payment.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A loan paid from the loan pool into the customer's wallet. */
public record Disbursement(UUID disbursementId, UUID loanId, UUID customerId, BigDecimal amount, String currency,
        String status, Instant createdAt) {

    @Override
    public String toString() {
        return "Disbursement[status=" + status + "]";
    }
}
