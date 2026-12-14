package lk.apexbank.loan.domain;

import java.util.UUID;

/** What loan-service needs from customer-service. */
public interface CustomerClient {

    /**
     * Asks on the customer's behalf, with the token of the current request.
     *
     * @return false for a customer who is not verified, or has no profile at all
     * @throws lk.apexbank.common.error.DownstreamUnavailableException if the answer cannot be had
     */
    boolean isKycVerified(UUID customerId);
}
