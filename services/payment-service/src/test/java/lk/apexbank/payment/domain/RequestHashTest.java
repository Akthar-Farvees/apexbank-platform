package lk.apexbank.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RequestHashTest {

    private static final UUID TO = UUID.randomUUID();

    @Test
    void ignoresHowTheAmountWasWritten() {
        assertThat(RequestHash.transfer(TO, new BigDecimal("1000"), "LKR", "n"))
                .hasSize(64)
                .isEqualTo(RequestHash.transfer(TO, new BigDecimal("1000.00"), "LKR", "n"))
                .isEqualTo(RequestHash.transfer(TO, new BigDecimal("1E3"), "LKR", "n"));
    }

    @Test
    void differsWhenTheMeaningDiffers() {
        BigDecimal amount = new BigDecimal("10.00");
        assertThat(List.of(
                RequestHash.transfer(TO, amount, "LKR", null),
                RequestHash.transfer(TO, amount, "LKR", ""),
                RequestHash.transfer(TO, amount, "LKR", "null"),
                RequestHash.transfer(TO, new BigDecimal("10.01"), "LKR", null),
                RequestHash.transfer(UUID.randomUUID(), amount, "LKR", null),
                RequestHash.disbursement(TO, TO, amount, "LKR")))
                .doesNotHaveDuplicates();
    }
}
