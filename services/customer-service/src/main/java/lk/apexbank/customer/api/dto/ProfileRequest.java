package lk.apexbank.customer.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lk.apexbank.common.util.Masking;
import lk.apexbank.customer.domain.NicNumbers;

public record ProfileRequest(
        @NotBlank @Size(max = 100) @Pattern(regexp = ProfileRequest.NO_NUL) String fullName,
        @NotNull @Pattern(regexp = "^\\+94\\d{9}$", message = "must be +94 followed by 9 digits") String phone,
        @NotNull @Pattern(regexp = NicNumbers.PATTERN, message = "must be 9 digits and V or X, or 12 digits")
        String nic,
        @NotBlank @Size(max = 250) @Pattern(regexp = ProfileRequest.NO_NUL) String address) {

    /** PostgreSQL cannot store the NUL character. */
    static final String NO_NUL = "[^\\x00]*";

    @Override
    public String toString() {
        return "ProfileRequest[nic=" + Masking.nic(nic) + ", phone=" + Masking.phone(phone) + "]";
    }
}
