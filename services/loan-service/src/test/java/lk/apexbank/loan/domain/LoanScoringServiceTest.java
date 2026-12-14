package lk.apexbank.loan.domain;

import static lk.apexbank.loan.domain.DecisionReason.AMOUNT_OUT_OF_RANGE;
import static lk.apexbank.loan.domain.DecisionReason.EXISTING_ACTIVE_LOAN;
import static lk.apexbank.loan.domain.DecisionReason.KYC_NOT_VERIFIED;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import lk.apexbank.loan.config.LoanProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LoanScoringServiceTest {

    private final LoanScoringService scoring = new LoanScoringService(new LoanProperties(
            new BigDecimal("5000.00"), new BigDecimal("100000.00"), new BigDecimal("0.015"), 1, 24,
            new LoanProperties.Disbursement(Duration.ofSeconds(30), Duration.ofSeconds(60), Duration.ofSeconds(25)),
            null, null));

    @ParameterizedTest
    @CsvSource({"4999.99,false", "5000.00,true", "100000.00,true", "100000.01,false"})
    void lendsOnlyWithinTheLimitsInclusive(String amount, boolean within) {
        assertThat(scoring.assess(true, new BigDecimal(amount), false))
                .containsExactlyElementsOf(within ? java.util.List.of() : java.util.List.of(AMOUNT_OUT_OF_RANGE));
    }

    @Test
    void reportsEveryRuleThatFails() {
        assertThat(scoring.assess(false, BigDecimal.ONE, true))
                .containsExactly(KYC_NOT_VERIFIED, AMOUNT_OUT_OF_RANGE, EXISTING_ACTIVE_LOAN);
    }

    @ParameterizedTest
    @CsvSource({
            "50000.00, 6,  54500.00,  9083.33",
            "5000.00,  1,  5075.00,   5075.00",
            "100000.00,24, 136000.00, 5666.67",
            // Ties round to the even cent: 0.545 down to 0.54
            "0.50,     6,  0.54,      0.09"})
    void chargesFlatInterest(String amount, int term, String total, String installment) {
        Repayment repayment = scoring.repayment(new BigDecimal(amount), term);

        assertThat(repayment.totalRepayable()).isEqualTo(new BigDecimal(total));
        assertThat(repayment.monthlyInstallment()).isEqualTo(new BigDecimal(installment));
    }

    @ParameterizedTest
    @CsvSource({"100.01,50.00", "100.03,50.02"})
    void roundsAHalfCentInstallmentToTheEvenCent(String amount, String installment) {
        assertThat(Repayment.of(new BigDecimal(amount), 2, BigDecimal.ZERO).monthlyInstallment())
                .isEqualTo(new BigDecimal(installment));
    }

    @Test
    void hashesTheMeaningOfAnApplication() {
        String hash = new LoanApplicationCommand(new BigDecimal("5000"), 6, "p").requestHash();

        assertThat(hash).hasSize(64)
                .isEqualTo(new LoanApplicationCommand(new BigDecimal("5E+3"), 6, "p").requestHash())
                .isNotEqualTo(new LoanApplicationCommand(new BigDecimal("5000"), 7, "p").requestHash())
                .isNotEqualTo(new LoanApplicationCommand(new BigDecimal("5000"), 6, "q").requestHash());
    }
}
