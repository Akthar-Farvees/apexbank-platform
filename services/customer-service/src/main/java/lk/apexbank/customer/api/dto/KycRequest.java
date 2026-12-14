package lk.apexbank.customer.api.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lk.apexbank.common.util.Masking;

/** The type is a string so that only the two names are accepted, never an enum's ordinal. */
public record KycRequest(
        @NotNull @Pattern(regexp = "NIC|PASSPORT", message = "must be NIC or PASSPORT") String documentType,
        @NotNull @Size(min = 1, max = 20) String documentNumber) {

    @Override
    public String toString() {
        return "KycRequest[documentType=" + documentType + ", documentNumber=" + Masking.nic(documentNumber) + "]";
    }
}
