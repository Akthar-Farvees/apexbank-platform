package lk.apexbank.loan.domain;

/** Why an application was rejected. Reported in the loan, not as an HTTP error. */
public enum DecisionReason {
    KYC_NOT_VERIFIED,
    AMOUNT_OUT_OF_RANGE,
    EXISTING_ACTIVE_LOAN
}
