package lk.apexbank.payment.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import lk.apexbank.payment.persistence.LedgerEntryRepository;
import lk.apexbank.payment.persistence.WalletRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Double entry: one DEBIT, one CREDIT of the same amount, and both balances, in the caller's transaction. */
@Component
public class Ledger {

    private final WalletRepository wallets;
    private final LedgerEntryRepository entries;

    public Ledger(WalletRepository wallets, LedgerEntryRepository entries) {
        this.wallets = wallets;
        this.entries = entries;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void post(LedgerTransaction transaction, UUID debitWalletId, UUID creditWalletId, BigDecimal amount) {
        // Both rows are locked in one order by every transaction, so two of them cannot deadlock.
        List<Wallet> locked = wallets.lockInIdOrder(List.of(debitWalletId, creditWalletId));
        wallet(locked, debitWalletId).debit(amount);
        wallet(locked, creditWalletId).credit(amount);
        entries.save(new LedgerEntry(transaction.getId(), debitWalletId, Direction.DEBIT, amount,
                transaction.getCreatedAt()));
        entries.save(new LedgerEntry(transaction.getId(), creditWalletId, Direction.CREDIT, amount,
                transaction.getCreatedAt()));
    }

    private static Wallet wallet(List<Wallet> locked, UUID id) {
        return locked.stream().filter(w -> w.getId().equals(id)).findFirst().orElseThrow();
    }
}
