package lk.apexbank.customer.domain;

import org.springframework.stereotype.Component;

/** Simulated verification: only a well-formed NIC equal to the one on the profile passes. */
@Component
public class KycVerifier {

    public KycStatus verify(DocumentType type, String documentNumber, String profileNic) {
        boolean verified = type == DocumentType.NIC
                && NicNumbers.isValid(documentNumber)
                && NicNumbers.same(documentNumber, profileNic);
        return verified ? KycStatus.VERIFIED : KycStatus.REJECTED;
    }
}
