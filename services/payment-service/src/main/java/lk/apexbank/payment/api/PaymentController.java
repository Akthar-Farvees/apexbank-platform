package lk.apexbank.payment.api;

import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import lk.apexbank.common.security.CurrentUser;
import lk.apexbank.payment.api.dto.PaymentRequest;
import lk.apexbank.payment.api.dto.PaymentResponse;
import lk.apexbank.payment.domain.Payment;
import lk.apexbank.payment.domain.PaymentService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PaymentController {

    private final PaymentService payments;
    private final CurrentUser currentUser;

    public PaymentController(PaymentService payments, CurrentUser currentUser) {
        this.payments = payments;
        this.currentUser = currentUser;
    }

    /** A replay answers exactly as the first request did. */
    @PostMapping("/api/v1/payments")
    ResponseEntity<PaymentResponse> create(@RequestHeader(IdempotencyKeys.HEADER) String idempotencyKey,
            @Valid @RequestBody PaymentRequest request) {
        Payment payment = payments.transfer(currentUser.userId(), IdempotencyKeys.require(idempotencyKey),
                request.recipientCustomerId(), request.amount(), request.note());
        return ResponseEntity.created(URI.create("/api/v1/payments/" + payment.paymentId()))
                .body(PaymentResponse.of(payment));
    }

    @GetMapping("/api/v1/payments/{paymentId}")
    PaymentResponse get(@PathVariable UUID paymentId) {
        return PaymentResponse.of(payments.get(paymentId, currentUser.userId()));
    }
}
