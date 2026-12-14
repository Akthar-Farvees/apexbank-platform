package lk.apexbank.payment.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A completed transfer between two customers. */
public record Payment(UUID paymentId, UUID senderCustomerId, UUID recipientCustomerId, BigDecimal amount,
        String currency, String note, String status, Instant createdAt) {

    public static final String COMPLETED = "COMPLETED";

    /** Without the note, amount and customer IDs, which must not be logged. */
    @Override
    public String toString() {
        return "Payment[status=" + status + "]";
    }
}
