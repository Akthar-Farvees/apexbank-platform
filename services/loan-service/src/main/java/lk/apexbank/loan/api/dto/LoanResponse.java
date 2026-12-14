package lk.apexbank.loan.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lk.apexbank.loan.domain.Decision;
import lk.apexbank.loan.domain.DecisionReason;
import lk.apexbank.loan.domain.Loan;
import lk.apexbank.loan.domain.LoanStatus;

/** The repayment terms are left out of a rejected loan. */
public record LoanResponse(UUID loanId, BigDecimal amount, int termMonths, String purpose, LoanStatus status,
        Decision decision, List<DecisionReason> decisionReasons,
        @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal interestRateMonthly,
        @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal totalRepayable,
        @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal monthlyInstallment,
        Instant createdAt) {

    public static LoanResponse of(Loan loan) {
        BigDecimal rate = loan.getInterestRateMonthly();
        return new LoanResponse(loan.getId(), loan.getAmount(), loan.getTermMonths(), loan.getPurpose(),
                loan.getStatus(), loan.decision(), loan.getDecisionReasons(),
                rate == null ? null : rate.stripTrailingZeros(), loan.getTotalRepayable(),
                loan.getMonthlyInstallment(), loan.getCreatedAt());
    }

    @Override
    public String toString() {
        return "LoanResponse[status=" + status + "]";
    }
}
