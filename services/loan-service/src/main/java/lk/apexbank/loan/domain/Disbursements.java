package lk.apexbank.loan.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import lk.apexbank.common.util.Masking;
import lk.apexbank.loan.persistence.LoanRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** One attempt to pay out an approved loan, and the status that follows from it. */
@Component
public class Disbursements {

    private static final Logger log = LoggerFactory.getLogger(Disbursements.class);

    private final PaymentClient payments;
    private final LoanRepository loans;

    public Disbursements(PaymentClient payments, LoanRepository loans) {
        this.payments = payments;
        this.loans = loans;
    }

    /** DISBURSED only after a 201 from payment-service, otherwise DISBURSEMENT_PENDING for the job. */
    public void disburse(Loan loan) {
        boolean paid = payments.disburse(loan.getId(), loan.getCustomerId(), loan.getAmount());
        LoanStatus status = paid ? LoanStatus.DISBURSED : LoanStatus.DISBURSEMENT_PENDING;
        // Updates nothing if the loan is no longer awaiting payment, so DISBURSED is never overwritten.
        loans.recordAttempt(loan.getId(), status.name(), Instant.now().truncatedTo(ChronoUnit.MICROS));
        log.info("Disbursement attempt loanId={} status={}", Masking.id(loan.getId()), status);
    }
}
