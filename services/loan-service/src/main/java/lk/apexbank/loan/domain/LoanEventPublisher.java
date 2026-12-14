package lk.apexbank.loan.domain;

/**
 * Tells the rest of the platform about loan decisions. Phase 1 calls notification-service; Phase 5 replaces
 * that with an outbox and SNS. Implementations must not throw.
 */
public interface LoanEventPublisher {

    void loanDecided(LoanDecided event);
}
