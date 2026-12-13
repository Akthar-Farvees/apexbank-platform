package lk.apexbank.identity.api.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lk.apexbank.identity.api.validation.MaxUtf8Bytes;
import lk.apexbank.identity.api.validation.MinCharacters;
import lk.apexbank.identity.domain.PasswordLimits;

public record RegisterRequest(
        @NotBlank @Email @Size(max = 254)
        @Pattern(regexp = Patterns.NO_CONTROL_CHARACTERS, message = Patterns.NO_CONTROL_MESSAGE)
        String email,
        @NotNull @MinCharacters(PasswordLimits.MIN_CHARACTERS) @Size(max = 72) @MaxUtf8Bytes
        @Pattern(regexp = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d).*$",
                message = "must contain an upper-case letter, a lower-case letter and a digit")
        String password,
        @NotBlank @Size(max = 100)
        @Pattern(regexp = Patterns.NO_CONTROL_CHARACTERS, message = Patterns.NO_CONTROL_MESSAGE)
        String fullName) {

    @Override
    public String toString() {
        return "RegisterRequest[redacted]";
    }
}
