package lk.apexbank.loan.domain;

import java.math.BigDecimal;
import java.util.UUID;

/** What loan-service needs from payment-service. */
public interface PaymentClient {

    /**
     * Pays the loan out, at most once however often it is called.
     *
     * @return true only when payment-service answered 201; any failure is logged and reported as false
     */
    boolean disburse(UUID loanId, UUID customerId, BigDecimal amount);
}
