package lk.apexbank.loan.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * An application and its outcome. It is inserted with its decision; afterwards only the status moves, by
 * the conditional updates in the repository.
 */
@Entity
@Table(name = "loan")
public class Loan {

    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(nullable = false)
    private BigDecimal amount;

    @Column(name = "term_months", nullable = false)
    private int termMonths;

    @Column(nullable = false)
    private String purpose;

    @Column(name = "interest_rate_monthly")
    private BigDecimal interestRateMonthly;

    @Column(name = "total_repayable")
    private BigDecimal totalRepayable;

    @Column(name = "monthly_installment")
    private BigDecimal monthlyInstallment;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private LoanStatus status;

    @Convert(converter = DecisionReasonsConverter.class)
    @Column(name = "decision_reasons", nullable = false)
    private List<DecisionReason> decisionReasons;

    @Column(name = "idempotency_key", nullable = false)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false)
    private String requestHash;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    // Null until stored, which is how Spring Data knows to insert.
    @Version
    private Long version;

    protected Loan() {
    }

    private Loan(UUID customerId, LoanApplicationCommand application, String idempotencyKey, String requestHash,
            Instant now) {
        this.id = UUID.randomUUID();
        this.customerId = customerId;
        this.amount = application.amount();
        this.termMonths = application.termMonths();
        this.purpose = application.purpose();
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.createdAt = now;
        this.updatedAt = now;
    }

    static Loan approved(UUID customerId, LoanApplicationCommand application, Repayment repayment,
            String idempotencyKey, String requestHash, Instant now) {
        Loan loan = new Loan(customerId, application, idempotencyKey, requestHash, now);
        loan.status = LoanStatus.APPROVED;
        loan.decisionReasons = List.of();
        loan.interestRateMonthly = repayment.monthlyRate();
        loan.totalRepayable = repayment.totalRepayable();
        loan.monthlyInstallment = repayment.monthlyInstallment();
        return loan;
    }

    static Loan rejected(UUID customerId, LoanApplicationCommand application, List<DecisionReason> reasons,
            String idempotencyKey, String requestHash, Instant now) {
        Loan loan = new Loan(customerId, application, idempotencyKey, requestHash, now);
        loan.status = LoanStatus.REJECTED;
        loan.decisionReasons = List.copyOf(reasons);
        return loan;
    }

    public Decision decision() {
        return status == LoanStatus.REJECTED ? Decision.REJECTED : Decision.APPROVED;
    }

    public UUID getId() {
        return id;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public int getTermMonths() {
        return termMonths;
    }

    public String getPurpose() {
        return purpose;
    }

    public BigDecimal getInterestRateMonthly() {
        return interestRateMonthly;
    }

    public BigDecimal getTotalRepayable() {
        return totalRepayable;
    }

    public BigDecimal getMonthlyInstallment() {
        return monthlyInstallment;
    }

    public LoanStatus getStatus() {
        return status;
    }

    public List<DecisionReason> getDecisionReasons() {
        return decisionReasons;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
