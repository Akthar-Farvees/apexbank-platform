package lk.apexbank.payment.api;

import jakarta.validation.Valid;
import lk.apexbank.common.security.CurrentUser;
import lk.apexbank.common.security.OwnershipGuard;
import lk.apexbank.common.security.Subjects;
import lk.apexbank.payment.api.dto.DisbursementRequest;
import lk.apexbank.payment.api.dto.DisbursementResponse;
import lk.apexbank.payment.domain.DisbursementService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** For loan-service. The security filter chain decides which tokens get this far. */
@RestController
public class DisbursementController {

    private final DisbursementService disbursements;
    private final CurrentUser currentUser;
    private final OwnershipGuard ownership;

    public DisbursementController(DisbursementService disbursements, CurrentUser currentUser,
            OwnershipGuard ownership) {
        this.disbursements = disbursements;
        this.currentUser = currentUser;
        this.ownership = ownership;
    }

    @PostMapping("/internal/v1/disbursements")
    @ResponseStatus(HttpStatus.CREATED)
    DisbursementResponse create(@RequestHeader(IdempotencyKeys.HEADER) String idempotencyKey,
            @Valid @RequestBody DisbursementRequest request) {
        if (!Subjects.isService(currentUser.subject())) {
            ownership.requireOwner(request.customerId());
        }
        return DisbursementResponse.of(disbursements.disburse(IdempotencyKeys.require(idempotencyKey),
                request.loanId(), request.customerId(), request.amount()));
    }
}
