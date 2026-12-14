package lk.apexbank.customer.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CustomerTest {

    private final Customer customer = new Customer(UUID.randomUUID(), "Nimal", "+94771234567", "912345678V",
            "Nugegoda", Instant.EPOCH);

    @Test
    void startsWithoutKyc() {
        assertThat(customer.getKycStatus()).isEqualTo(KycStatus.NOT_SUBMITTED);
    }

    @Test
    void keepsTheKycResultWhileTheNicStaysTheSame() {
        customer.recordKyc(KycStatus.VERIFIED, Instant.now());

        customer.update("Nimal Perera", "+94777654321", "912345678v", "Kandy", Instant.now());

        assertThat(customer.getKycStatus()).isEqualTo(KycStatus.VERIFIED);
        assertThat(customer.getAddress()).isEqualTo("Kandy");
    }

    @Test
    void discardsTheKycResultWhenTheNicChanges() {
        customer.recordKyc(KycStatus.VERIFIED, Instant.now());

        customer.update("Nimal", "+94771234567", "199123456789", "Nugegoda", Instant.now());

        assertThat(customer.getKycStatus()).isEqualTo(KycStatus.NOT_SUBMITTED);
    }
}
