package lk.apexbank.payment.api;

import jakarta.validation.Valid;
import lk.apexbank.payment.api.dto.DisbursementRequest;
import lk.apexbank.payment.api.dto.DisbursementResponse;
import lk.apexbank.payment.domain.DisbursementService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** For loan-service. The security filter chain admits only a service with the disbursement scope. */
@RestController
public class DisbursementController {

    private final DisbursementService disbursements;

    public DisbursementController(DisbursementService disbursements) {
        this.disbursements = disbursements;
    }

    @PostMapping("/internal/v1/disbursements")
    @ResponseStatus(HttpStatus.CREATED)
    DisbursementResponse create(@RequestHeader(IdempotencyKeys.HEADER) String idempotencyKey,
            @Valid @RequestBody DisbursementRequest request) {
        return DisbursementResponse.of(disbursements.disburse(IdempotencyKeys.require(idempotencyKey),
                request.loanId(), request.customerId(), request.amount()));
    }
}
