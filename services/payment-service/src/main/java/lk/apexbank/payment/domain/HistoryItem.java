package lk.apexbank.payment.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One wallet's side of a ledger transaction. */
public record HistoryItem(UUID transactionId, TransactionType type, Direction direction, BigDecimal amount,
        UUID referenceId, Instant createdAt) {
}
