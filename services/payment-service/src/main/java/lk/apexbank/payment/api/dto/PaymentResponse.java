package lk.apexbank.payment.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lk.apexbank.payment.domain.Payment;

public record PaymentResponse(UUID paymentId, UUID senderCustomerId, UUID recipientCustomerId, BigDecimal amount,
        String currency, @JsonInclude(JsonInclude.Include.NON_NULL) String note, String status, Instant createdAt) {

    public static PaymentResponse of(Payment p) {
        return new PaymentResponse(p.paymentId(), p.senderCustomerId(), p.recipientCustomerId(), p.amount(),
                p.currency(), p.note(), p.status(), p.createdAt());
    }

    @Override
    public String toString() {
        return "PaymentResponse[status=" + status + "]";
    }
}
