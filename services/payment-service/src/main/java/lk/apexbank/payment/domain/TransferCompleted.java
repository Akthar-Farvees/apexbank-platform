package lk.apexbank.payment.domain;

import java.math.BigDecimal;
import java.util.UUID;

/** Published inside the transfer's transaction; acted on only if it commits. */
public record TransferCompleted(UUID paymentId, UUID senderCustomerId, UUID recipientCustomerId, BigDecimal amount) {

    @Override
    public String toString() {
        return "TransferCompleted";
    }
}
