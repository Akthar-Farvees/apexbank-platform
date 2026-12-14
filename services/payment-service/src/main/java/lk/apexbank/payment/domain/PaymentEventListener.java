package lk.apexbank.payment.domain;

import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Publishes only what has committed, and off the request thread, so that nothing downstream can delay,
 * fail or roll back a payment.
 */
@Component
public class PaymentEventListener {

    /** A bounded executor: when it is full the event is logged and dropped. */
    public static final String EXECUTOR = "notificationExecutor";

    private final PaymentEventPublisher publisher;

    public PaymentEventListener(PaymentEventPublisher publisher) {
        this.publisher = publisher;
    }

    @Async(EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(TransferCompleted event) {
        publisher.transferCompleted(event);
    }

    @Async(EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(DisbursementCompleted event) {
        publisher.disbursementCompleted(event);
    }
}
