package lk.apexbank.payment.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lk.apexbank.payment.domain.Disbursement;

public record DisbursementResponse(UUID disbursementId, UUID loanId, UUID customerId, BigDecimal amount,
        String currency, String status, Instant createdAt) {

    public static DisbursementResponse of(Disbursement d) {
        return new DisbursementResponse(d.disbursementId(), d.loanId(), d.customerId(), d.amount(), d.currency(),
                d.status(), d.createdAt());
    }

    @Override
    public String toString() {
        return "DisbursementResponse[status=" + status + "]";
    }
}
