package lk.apexbank.loan.api.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import lk.apexbank.loan.domain.LoanApplicationCommand;

/**
 * The bounds here are those of the request schema; the 5,000 to 100,000 range is a business rule. The term
 * is read as a decimal so that 6.5 is refused rather than truncated to 6.
 */
public record LoanRequest(
        @NotNull @DecimalMin("0.01") @DecimalMax("10000000.00") @Digits(integer = 17, fraction = 2) BigDecimal amount,
        @NotNull @Digits(integer = 9, fraction = 0, message = "must be a whole number") @LoanTerm BigDecimal termMonths,
        @NotBlank @Pattern(regexp = LoanRequest.PURPOSE_PATTERN, message = "must be 1 to 200 characters")
        String purpose) {

    /** Counted in characters, as the database counts them. No NUL or half of a surrogate pair. */
    static final String PURPOSE_PATTERN = "[^\\x00\\p{Cs}]{1,200}";

    public LoanApplicationCommand toCommand() {
        return new LoanApplicationCommand(amount, termMonths.intValueExact(), purpose);
    }

    /** Without the amount and purpose, which must not be logged. */
    @Override
    public String toString() {
        return "LoanRequest";
    }
}
