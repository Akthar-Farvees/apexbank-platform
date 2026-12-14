package lk.apexbank.payment.domain;

/**
 * Tells the rest of the platform about completed movements of money. Phase 1 calls notification-service;
 * Phase 5 replaces that with an outbox and SNS. Implementations must not throw.
 */
public interface PaymentEventPublisher {

    void transferCompleted(TransferCompleted event);

    void disbursementCompleted(DisbursementCompleted event);
}
