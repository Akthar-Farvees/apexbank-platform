package lk.apexbank.payment.api.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.util.UUID;

public record PaymentRequest(
        @NotNull UUID recipientCustomerId,
        @NotNull @Digits(integer = 17, fraction = 2) @TransferAmount BigDecimal amount,
        @NotNull @Pattern(regexp = "LKR", message = "must be LKR") String currency,
        @Pattern(regexp = PaymentRequest.NOTE_PATTERN, message = "must be at most 140 characters") String note) {

    /** Counted in characters, as the database counts them. No NUL or half of a surrogate pair. */
    static final String NOTE_PATTERN = "[^\\x00\\p{Cs}]{0,140}";

    /** Without the note, amount and recipient, which must not be logged. */
    @Override
    public String toString() {
        return "PaymentRequest";
    }
}
