package lk.apexbank.loan.domain;

public enum LoanStatus {
    SUBMITTED,
    APPROVED,
    REJECTED,
    DISBURSEMENT_PENDING,
    DISBURSED;

    /** A customer may have only one loan in any of these; mirrors the partial unique index. */
    public static final java.util.Set<LoanStatus> ACTIVE =
            java.util.Set.of(SUBMITTED, APPROVED, DISBURSEMENT_PENDING, DISBURSED);
}
