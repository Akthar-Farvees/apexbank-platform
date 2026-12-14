package lk.apexbank.loan.domain;

import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Publishes only committed decisions, off the request thread. */
@Component
public class LoanEventListener {

    /** A bounded executor: when it is full the event is logged and dropped. */
    public static final String EXECUTOR = "notificationExecutor";

    private final LoanEventPublisher publisher;

    public LoanEventListener(LoanEventPublisher publisher) {
        this.publisher = publisher;
    }

    @Async(EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(LoanDecided event) {
        publisher.loanDecided(event);
    }
}
