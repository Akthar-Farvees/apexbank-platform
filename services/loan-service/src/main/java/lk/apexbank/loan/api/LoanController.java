package lk.apexbank.loan.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import java.util.UUID;
import lk.apexbank.common.error.BadRequestException;
import lk.apexbank.common.security.CurrentUser;
import lk.apexbank.loan.api.dto.LoanPage;
import lk.apexbank.loan.api.dto.LoanRequest;
import lk.apexbank.loan.api.dto.LoanResponse;
import lk.apexbank.loan.domain.Loan;
import lk.apexbank.loan.domain.LoanService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The caller's own loans: the customer is always the token's {@code sub}. */
@RestController
public class LoanController {

    /** Above this, the row offset no longer fits in an int. */
    private static final int MAX_PAGE = Integer.MAX_VALUE / 100;

    private final LoanService loans;
    private final CurrentUser currentUser;

    public LoanController(LoanService loans, CurrentUser currentUser) {
        this.loans = loans;
        this.currentUser = currentUser;
    }

    @PostMapping("/api/v1/loans")
    ResponseEntity<LoanResponse> apply(@RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody LoanRequest request) {
        // Checked here: an annotation on the header would change how errors in the body are reported.
        if (idempotencyKey.isBlank() || idempotencyKey.length() > 100) {
            throw new BadRequestException("Idempotency-Key must be 1 to 100 characters");
        }
        Loan loan = loans.apply(currentUser.userId(), idempotencyKey, request.toCommand());
        return ResponseEntity.created(URI.create("/api/v1/loans/" + loan.getId())).body(LoanResponse.of(loan));
    }

    @GetMapping("/api/v1/loans/{loanId}")
    LoanResponse get(@PathVariable UUID loanId) {
        return LoanResponse.of(loans.get(loanId, currentUser.userId()));
    }

    @GetMapping("/api/v1/loans")
    LoanPage mine(@RequestParam(defaultValue = "0") @Min(0) @Max(MAX_PAGE) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return LoanPage.of(loans.newestFor(currentUser.userId(), page, size));
    }
}
