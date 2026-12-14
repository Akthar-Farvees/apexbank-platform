package lk.apexbank.payment.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import lk.apexbank.payment.persistence.LedgerEntryRepository;
import lk.apexbank.payment.persistence.WalletRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WalletService {

    private final WalletRepository wallets;
    private final LedgerEntryRepository entries;

    public WalletService(WalletRepository wallets, LedgerEntryRepository entries) {
        this.wallets = wallets;
        this.entries = entries;
    }

    /** The customer's wallet, created empty on first use. Safe to call concurrently. */
    @Transactional
    public Wallet getOrCreate(UUID customerId) {
        ensureExists(customerId);
        return wallets.findByCustomerId(customerId).orElseThrow();
    }

    /** Waits for a concurrent creation of the same wallet, then does nothing instead of failing. */
    @Transactional
    public void ensureExists(UUID customerId) {
        wallets.insertIfAbsent(UUID.randomUUID(), customerId, Instant.now().truncatedTo(ChronoUnit.MICROS));
    }

    /** Newest first. A customer without a wallet has no history; reading it creates nothing. */
    @Transactional(readOnly = true)
    public Page<HistoryItem> history(UUID customerId, int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        return wallets.findIdByCustomerId(customerId)
                .map(walletId -> entries.history(walletId, pageable))
                .orElseGet(() -> new PageImpl<>(List.of(), pageable, 0));
    }
}
