package lk.apexbank.loan.domain;

import java.math.BigDecimal;
import lk.apexbank.common.money.Money;

/** Flat monthly interest on the amount borrowed. */
public record Repayment(BigDecimal monthlyRate, BigDecimal totalRepayable, BigDecimal monthlyInstallment) {

    public static Repayment of(BigDecimal amount, int termMonths, BigDecimal monthlyRate) {
        BigDecimal factor = BigDecimal.ONE.add(monthlyRate.multiply(BigDecimal.valueOf(termMonths)));
        BigDecimal total = Money.of(amount.multiply(factor));
        return new Repayment(monthlyRate, total, Money.divide(total, termMonths));
    }
}
