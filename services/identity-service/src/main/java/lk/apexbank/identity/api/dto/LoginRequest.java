package lk.apexbank.identity.api.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lk.apexbank.identity.api.validation.MaxUtf8Bytes;

public record LoginRequest(
        @NotBlank @Email @Size(max = 254)
        @Pattern(regexp = Patterns.NO_CONTROL_CHARACTERS, message = Patterns.NO_CONTROL_MESSAGE)
        String email,
        @NotEmpty @Size(max = 72) @MaxUtf8Bytes String password) {

    @Override
    public String toString() {
        return "LoginRequest[redacted]";
    }
}
