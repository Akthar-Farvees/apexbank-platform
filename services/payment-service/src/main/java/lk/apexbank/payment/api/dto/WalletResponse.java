package lk.apexbank.payment.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lk.apexbank.payment.domain.Wallet;

public record WalletResponse(UUID walletId, UUID customerId, BigDecimal balance, String currency,
        Instant createdAt) {

    public static WalletResponse of(Wallet w) {
        return new WalletResponse(w.getId(), w.getCustomerId(), w.getBalance(), w.getCurrency(), w.getCreatedAt());
    }

    @Override
    public String toString() {
        return "WalletResponse";
    }
}
