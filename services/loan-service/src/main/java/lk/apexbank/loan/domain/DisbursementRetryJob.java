package lk.apexbank.loan.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import lk.apexbank.common.web.CorrelationId;
import lk.apexbank.loan.config.LoanProperties;
import lk.apexbank.loan.persistence.LoanRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Finishes disbursements that the request could not. Each loan is claimed, paid and recorded in a short
 * transaction of its own, so a row is locked only for its own call. Other instances skip a locked row, so no
 * two work the same loan at once. A crash releases the lock, and paying again is safe: the Idempotency-Key is
 * the loan's.
 */
@Component
public class DisbursementRetryJob {

    private static final Logger log = LoggerFactory.getLogger(DisbursementRetryJob.class);

    private final LoanRepository loans;
    private final Disbursements disbursements;
    private final LoanProperties.Disbursement settings;
    private final TransactionTemplate transactions;

    public DisbursementRetryJob(LoanRepository loans, Disbursements disbursements, LoanProperties properties,
            PlatformTransactionManager transactionManager) {
        this.loans = loans;
        this.disbursements = disbursements;
        this.settings = properties.disbursement();
        this.transactions = new TransactionTemplate(transactionManager);
    }

    /**
     * Tries due loans, each once, least recently tried first, until none can be claimed or the run's time
     * budget is used up. No claim starts after that; failed and untried loans are ordered so that the untried
     * come first next time.
     */
    @Scheduled(initialDelayString = "${apexbank.loan.disbursement.retry-interval}",
            fixedDelayString = "${apexbank.loan.disbursement.retry-interval}")
    public void run() {
        MDC.put(CorrelationId.MDC_KEY, UUID.randomUUID().toString());
        try {
            Instant started = Instant.now().truncatedTo(ChronoUnit.MICROS);
            Instant staleBefore = started.minus(settings.approvedStaleAfter());
            long deadline = System.nanoTime() + settings.runTimeBudget().toNanos();
            boolean claimed = true;
            while (claimed && System.nanoTime() < deadline) {
                claimed = transactions.execute(status -> retryOne(started, staleBefore));
            }
        } finally {
            MDC.remove(CorrelationId.MDC_KEY);
        }
    }

    /** @return false when no loan is due that someone else is not already working */
    private boolean retryOne(Instant started, Instant staleBefore) {
        Optional<Loan> due = loans.claimDue(started, staleBefore);
        due.ifPresent(disbursements::disburse);
        return due.isPresent();
    }
}
