package lk.apexbank.customer.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class KycVerifierTest {

    private final KycVerifier verifier = new KycVerifier();

    @ParameterizedTest
    @CsvSource({
            // type, document number, profile NIC, result
            "NIC,      912345678V,    912345678V,   VERIFIED",
            "NIC,      912345678v,    912345678V,   VERIFIED",
            "NIC,      912345678X,    912345678x,   VERIFIED",
            "NIC,      199123456789,  199123456789, VERIFIED",
            "NIC,      912345679V,    912345678V,   REJECTED",
            "NIC,      912345678X,    912345678V,   REJECTED",
            "NIC,      199123456780,  199123456789, REJECTED",
            "NIC,      912345678V,    199123456789, REJECTED",
            "NIC,      91234567V,     91234567V,    REJECTED",
            "NIC,      912345678A,    912345678A,   REJECTED",
            "NIC,      1991234567890, 1991234567890, REJECTED",
            "NIC,      N1234567,      912345678V,   REJECTED",
            "PASSPORT, 912345678V,    912345678V,   REJECTED",
            "PASSPORT, N1234567,      912345678V,   REJECTED"})
    void verifiesOnlyAWellFormedNicThatMatchesTheProfile(DocumentType type, String document, String profileNic,
            KycStatus expected) {
        assertThat(verifier.verify(type, document, profileNic)).isEqualTo(expected);
    }
}
