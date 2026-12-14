package lk.apexbank.payment.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lk.apexbank.common.money.Money;
import lk.apexbank.payment.domain.Direction;
import lk.apexbank.payment.domain.HistoryItem;
import lk.apexbank.payment.domain.TransactionType;
import org.springframework.data.domain.Page;

public record TransactionPage(List<Item> content, int page, int size, long totalElements, int totalPages) {

    public record Item(UUID transactionId, TransactionType type, Direction direction, BigDecimal amount,
            String currency, UUID referenceId, Instant createdAt) {

        static Item of(HistoryItem h) {
            return new Item(h.transactionId(), h.type(), h.direction(), h.amount(), Money.CURRENCY,
                    h.referenceId(), h.createdAt());
        }
    }

    public static TransactionPage of(Page<HistoryItem> page) {
        return new TransactionPage(page.getContent().stream().map(Item::of).toList(), page.getNumber(),
                page.getSize(), page.getTotalElements(), page.getTotalPages());
    }
}
