package lk.apexbank.payment.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.util.UUID;

public record DisbursementRequest(
        @NotNull UUID loanId,
        @NotNull UUID customerId,
        @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal amount,
        @NotNull @Pattern(regexp = "LKR", message = "must be LKR") String currency) {

    @Override
    public String toString() {
        return "DisbursementRequest";
    }
}
