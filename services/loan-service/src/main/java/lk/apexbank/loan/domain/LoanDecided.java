package lk.apexbank.loan.domain;

import java.util.UUID;

/** Published inside the transaction that stores the decision; acted on only if it commits. */
public record LoanDecided(UUID loanId, UUID customerId, Decision decision) {

    @Override
    public String toString() {
        return "LoanDecided[" + decision + "]";
    }
}
