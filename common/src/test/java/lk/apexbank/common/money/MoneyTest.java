package lk.apexbank.common.money;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MoneyTest {

    @ParameterizedTest
    @CsvSource({"0.005,0.00", "0.015,0.02", "0.01,0.01", "5000,5000.00", "100000.00,100000.00",
            "200000.005,200000.00"})
    void scalesToTwoPlacesWithBankersRounding(String input, String expected) {
        assertThat(Money.of(input)).isEqualTo(new BigDecimal(expected));
    }

    @Test
    void dividesAtMoneyScale() {
        assertThat(Money.divide(new BigDecimal("54500.00"), 6)).isEqualTo(new BigDecimal("9083.33"));
        assertThat(Money.ZERO).isEqualTo(new BigDecimal("0.00"));
        assertThat(Money.CURRENCY).isEqualTo("LKR");
    }
}
