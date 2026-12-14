package lk.apexbank.loan.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lk.apexbank.common.error.BusinessRuleException;
import lk.apexbank.common.error.ErrorCode;
import lk.apexbank.common.error.ForbiddenException;
import lk.apexbank.common.error.NotFoundException;
import lk.apexbank.common.util.Masking;
import lk.apexbank.loan.persistence.LoanRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Applications: decide, store, then pay out. No transaction is ever held open across a remote call. */
@Service
public class LoanService {

    private static final Logger log = LoggerFactory.getLogger(LoanService.class);
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt", "id");

    private final LoanRepository loans;
    private final LoanScoringService scoring;
    private final CustomerClient customers;
    private final Disbursements disbursements;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;

    public LoanService(LoanRepository loans, LoanScoringService scoring, CustomerClient customers,
            Disbursements disbursements, ApplicationEventPublisher events,
            PlatformTransactionManager transactionManager) {
        this.loans = loans;
        this.scoring = scoring;
        this.customers = customers;
        this.disbursements = disbursements;
        this.events = events;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    /**
     * One loan per customer and Idempotency-Key. A repeat returns that loan as it is now. If the KYC status
     * cannot be had, nothing is stored and the same key can be tried again.
     */
    public Loan apply(UUID customerId, String idempotencyKey, LoanApplicationCommand application) {
        String hash = application.requestHash();
        Optional<Loan> earlier = replay(customerId, idempotencyKey, hash);
        if (earlier.isPresent()) {
            return earlier.get();
        }
        boolean verified = customers.isKycVerified(customerId);
        Loan loan;
        try {
            loan = store(customerId, idempotencyKey, hash, application, verified);
        } catch (DataIntegrityViolationException ex) {
            // Another request got there first: with this key, or with a loan that is now active.
            Optional<Loan> winner = replay(customerId, idempotencyKey, hash);
            if (winner.isPresent()) {
                return winner.get();
            }
            try {
                loan = store(customerId, idempotencyKey, hash, application, verified);
            } catch (DataIntegrityViolationException again) {
                return replay(customerId, idempotencyKey, hash).orElseThrow(() -> again);
            }
        }
        log.info("Loan decided loanId={} customerId={} decision={} reasons={}", Masking.id(loan.getId()),
                Masking.id(customerId), loan.decision(), loan.getDecisionReasons());
        if (loan.decision() == Decision.APPROVED) {
            disbursements.disburse(loan);
            return loans.findById(loan.getId()).orElseThrow();
        }
        return loan;
    }

    /** Owner only. */
    public Loan get(UUID loanId, UUID callerId) {
        Loan loan = loans.findById(loanId).orElseThrow(() -> new NotFoundException("Loan not found"));
        if (!loan.getCustomerId().equals(callerId)) {
            throw new ForbiddenException("You do not have access to this resource");
        }
        return loan;
    }

    public Page<Loan> newestFor(UUID customerId, int page, int size) {
        return loans.findByCustomerId(customerId, PageRequest.of(page, size, NEWEST_FIRST));
    }

    private Optional<Loan> replay(UUID customerId, String idempotencyKey, String hash) {
        return loans.findByCustomerIdAndIdempotencyKey(customerId, idempotencyKey).map(loan -> {
            if (!loan.getRequestHash().equals(hash)) {
                throw new BusinessRuleException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
                        "This Idempotency-Key was used for a different request");
            }
            return loan;
        });
    }

    /** The decision and the loan commit together; the unique indexes catch what a concurrent request did. */
    private Loan store(UUID customerId, String idempotencyKey, String hash, LoanApplicationCommand application,
            boolean verified) {
        return transactions.execute(status -> {
            boolean active = loans.existsByCustomerIdAndStatusIn(customerId, LoanStatus.ACTIVE);
            List<DecisionReason> reasons = scoring.assess(verified, application.amount(), active);
            Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
            Loan loan = reasons.isEmpty()
                    ? Loan.approved(customerId, application,
                            scoring.repayment(application.amount(), application.termMonths()), idempotencyKey,
                            hash, now)
                    : Loan.rejected(customerId, application, reasons, idempotencyKey, hash, now);
            loan = loans.saveAndFlush(loan);
            events.publishEvent(new LoanDecided(loan.getId(), customerId, loan.decision()));
            return loan;
        });
    }
}
