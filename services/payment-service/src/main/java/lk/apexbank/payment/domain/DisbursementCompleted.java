package lk.apexbank.payment.domain;

import java.math.BigDecimal;
import java.util.UUID;

/** Published inside a new disbursement's transaction; acted on only if it commits. */
public record DisbursementCompleted(UUID disbursementId, UUID customerId, BigDecimal amount) {

    @Override
    public String toString() {
        return "DisbursementCompleted";
    }
}
