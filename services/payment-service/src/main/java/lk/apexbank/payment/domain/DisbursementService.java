package lk.apexbank.payment.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import lk.apexbank.common.error.BusinessRuleException;
import lk.apexbank.common.error.ErrorCode;
import lk.apexbank.common.money.Money;
import lk.apexbank.common.util.Masking;
import lk.apexbank.payment.persistence.IdempotencyStore;
import lk.apexbank.payment.persistence.LedgerEntryRepository;
import lk.apexbank.payment.persistence.LedgerTransactionRepository;
import lk.apexbank.payment.persistence.WalletRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/** Pays a loan from the loan pool, once per loan. */
@Service
public class DisbursementService {

    private static final Logger log = LoggerFactory.getLogger(DisbursementService.class);
    private static final int CREATED = 201;

    private final WalletService walletService;
    private final WalletRepository wallets;
    private final LedgerTransactionRepository transactions;
    private final LedgerEntryRepository entries;
    private final IdempotencyStore idempotency;
    private final Ledger ledger;
    private final LockingTransactions locking;
    private final ApplicationEventPublisher events;

    public DisbursementService(WalletService walletService, WalletRepository wallets,
            LedgerTransactionRepository transactions, LedgerEntryRepository entries, IdempotencyStore idempotency,
            Ledger ledger, LockingTransactions locking, ApplicationEventPublisher events) {
        this.walletService = walletService;
        this.wallets = wallets;
        this.transactions = transactions;
        this.entries = entries;
        this.idempotency = idempotency;
        this.ledger = ledger;
        this.locking = locking;
        this.events = events;
    }

    /**
     * The idempotency record is scoped to the customer, not the caller, so a retry with a service token
     * finds the record of the first attempt made with the user's token. The ledger itself is the backstop:
     * a loan already paid is returned as it is, even after that record is purged.
     */
    public Disbursement disburse(String idempotencyKey, UUID loanId, UUID customerId, BigDecimal requested) {
        BigDecimal amount = Money.of(requested);
        String hash = RequestHash.disbursement(loanId, customerId, amount, Money.CURRENCY);
        try {
            return locking.execute(() -> alreadyPaid(loanId, customerId, amount)
                    .orElseGet(() -> pay(idempotencyKey, hash, loanId, customerId, amount)));
        } catch (DataIntegrityViolationException ex) {
            // Another request paid this loan in between: the unique index refused ours.
            return locking.execute(() -> alreadyPaid(loanId, customerId, amount)).orElseThrow(() -> ex);
        }
    }

    private Disbursement pay(String idempotencyKey, String hash, UUID loanId, UUID customerId, BigDecimal amount) {
        var replay = idempotency.claim(idempotencyKey, customerId, hash, Disbursement.class);
        if (replay.isPresent()) {
            return replay.get();
        }
        UUID id = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        // Before any wallet is locked: a concurrent payment of this loan waits, or fails, right here.
        LedgerTransaction transaction = transactions.saveAndFlush(
                new LedgerTransaction(id, TransactionType.DISBURSEMENT, loanId, idempotencyKey, null, now));
        walletService.ensureExists(customerId);
        UUID to = wallets.findIdByCustomerId(customerId).orElseThrow();
        ledger.post(transaction, Wallet.LOAN_POOL_ID, to, amount);

        Disbursement disbursement = new Disbursement(id, loanId, customerId, amount, Money.CURRENCY,
                Payment.COMPLETED, now);
        idempotency.complete(idempotencyKey, customerId, CREATED, disbursement);
        events.publishEvent(new DisbursementCompleted(id, customerId, amount));
        log.info("Disbursement posted disbursementId={} loanId={}", Masking.id(id), Masking.id(loanId));
        return disbursement;
    }

    /** The disbursement of this loan, if there is one. Different details are refused and not revealed. */
    private Optional<Disbursement> alreadyPaid(UUID loanId, UUID customerId, BigDecimal amount) {
        return transactions.findByTypeAndReferenceId(TransactionType.DISBURSEMENT, loanId).map(transaction -> {
            LedgerEntry credit = entries.findByTransactionId(transaction.getId()).stream()
                    .filter(e -> e.getDirection() == Direction.CREDIT)
                    .findFirst()
                    .orElseThrow();
            UUID paidTo = wallets.findById(credit.getWalletId()).orElseThrow().getCustomerId();
            if (!paidTo.equals(customerId) || credit.getAmount().compareTo(amount) != 0) {
                throw new BusinessRuleException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
                        "This request conflicts with an earlier one");
            }
            return new Disbursement(transaction.getId(), loanId, customerId, credit.getAmount(), Money.CURRENCY,
                    Payment.COMPLETED, transaction.getCreatedAt());
        });
    }
}
