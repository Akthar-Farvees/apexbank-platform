package lk.apexbank.payment.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lk.apexbank.common.error.BusinessRuleException;
import lk.apexbank.common.error.ErrorCode;
import lk.apexbank.common.error.ForbiddenException;
import lk.apexbank.common.error.NotFoundException;
import lk.apexbank.common.money.Money;
import lk.apexbank.common.util.Masking;
import lk.apexbank.payment.persistence.IdempotencyStore;
import lk.apexbank.payment.persistence.LedgerEntryRepository;
import lk.apexbank.payment.persistence.LedgerTransactionRepository;
import lk.apexbank.payment.persistence.WalletRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Transfers between customers. */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final int CREATED = 201;

    private final WalletRepository wallets;
    private final LedgerTransactionRepository transactions;
    private final LedgerEntryRepository entries;
    private final IdempotencyStore idempotency;
    private final Ledger ledger;
    private final LockingTransactions locking;
    private final ApplicationEventPublisher events;

    public PaymentService(WalletRepository wallets, LedgerTransactionRepository transactions,
            LedgerEntryRepository entries, IdempotencyStore idempotency, Ledger ledger,
            LockingTransactions locking, ApplicationEventPublisher events) {
        this.wallets = wallets;
        this.transactions = transactions;
        this.entries = entries;
        this.idempotency = idempotency;
        this.ledger = ledger;
        this.locking = locking;
        this.events = events;
    }

    /**
     * Moves money once per sender and Idempotency-Key. The key, the ledger and the response commit
     * together, so a failed transfer leaves no trace and may be retried with the same key.
     */
    public Payment transfer(UUID senderId, String idempotencyKey, UUID recipientId, BigDecimal requested,
            String note) {
        BigDecimal amount = Money.of(requested);
        String hash = RequestHash.transfer(recipientId, amount, Money.CURRENCY, note);
        return locking.execute(() -> {
            // First of all: a concurrent request with this key waits here, then replays.
            var replay = idempotency.claim(idempotencyKey, senderId, hash, Payment.class);
            if (replay.isPresent()) {
                return replay.get();
            }
            if (senderId.equals(recipientId)) {
                throw new BusinessRuleException(ErrorCode.SELF_TRANSFER, "You cannot pay yourself");
            }
            UUID to = wallets.findIdByCustomerId(recipientId).orElseThrow(() -> new BusinessRuleException(
                    ErrorCode.RECIPIENT_NOT_FOUND, "The recipient has no wallet"));
            UUID from = wallets.findIdByCustomerId(senderId).orElseThrow(() -> new BusinessRuleException(
                    ErrorCode.INSUFFICIENT_FUNDS, "Insufficient funds"));

            UUID id = UUID.randomUUID();
            Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
            LedgerTransaction transaction = transactions.saveAndFlush(
                    new LedgerTransaction(id, TransactionType.TRANSFER, id, idempotencyKey, note, now));
            ledger.post(transaction, from, to, amount);

            Payment payment = new Payment(id, senderId, recipientId, amount, Money.CURRENCY, note,
                    Payment.COMPLETED, now);
            idempotency.complete(idempotencyKey, senderId, CREATED, payment);
            events.publishEvent(new TransferCompleted(id, senderId, recipientId, amount));
            log.info("Payment posted paymentId={} sender={}", Masking.id(id), Masking.id(senderId));
            return payment;
        });
    }

    /** Only the sender and the recipient may read a payment. A disbursement is not a payment. */
    @Transactional(readOnly = true)
    public Payment get(UUID paymentId, UUID callerId) {
        LedgerTransaction transaction = transactions.findById(paymentId)
                .filter(t -> t.getType() == TransactionType.TRANSFER)
                .orElseThrow(() -> new NotFoundException("Payment not found"));
        List<LedgerEntry> sides = entries.findByTransactionId(paymentId);
        Map<UUID, UUID> owners = wallets.findAllById(sides.stream().map(LedgerEntry::getWalletId).toList()).stream()
                .collect(Collectors.toMap(Wallet::getId, Wallet::getCustomerId));
        Map<Direction, LedgerEntry> byDirection = sides.stream()
                .collect(Collectors.toMap(LedgerEntry::getDirection, Function.identity()));
        UUID sender = owners.get(byDirection.get(Direction.DEBIT).getWalletId());
        UUID recipient = owners.get(byDirection.get(Direction.CREDIT).getWalletId());
        if (!callerId.equals(sender) && !callerId.equals(recipient)) {
            throw new ForbiddenException("You do not have access to this resource");
        }
        return new Payment(paymentId, sender, recipient, byDirection.get(Direction.DEBIT).getAmount(),
                Money.CURRENCY, transaction.getNote(), Payment.COMPLETED, transaction.getCreatedAt());
    }
}
