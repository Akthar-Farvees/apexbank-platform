package lk.apexbank.notification.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** The type is a string so that only the names are accepted, never an enum's ordinal. */
public record NotificationRequest(
        @NotNull UUID customerId,
        @NotNull @Pattern(regexp = "LOAN_APPROVED|LOAN_REJECTED|LOAN_DISBURSED|PAYMENT_SENT|PAYMENT_RECEIVED",
                message = "is not a notification type") String type,
        @NotBlank @Size(max = 120) @Pattern(regexp = NotificationRequest.NO_NUL) String title,
        @NotBlank @Size(max = 500) @Pattern(regexp = NotificationRequest.NO_NUL) String message,
        @NotNull UUID referenceId) {

    /** PostgreSQL cannot store the NUL character. */
    static final String NO_NUL = "[^\\x00]*";

    /** Without the title and message, which may hold personal data. */
    @Override
    public String toString() {
        return "NotificationRequest[type=" + type + ", referenceId=" + referenceId + "]";
    }
}
