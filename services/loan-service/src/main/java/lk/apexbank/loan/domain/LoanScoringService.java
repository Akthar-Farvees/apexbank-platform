package lk.apexbank.loan.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import lk.apexbank.loan.config.LoanProperties;
import org.springframework.stereotype.Component;

/**
 * The lending rules. Every rule that fails is reported. The term (rule 3) is checked earlier, as a
 * validation error.
 */
@Component
public class LoanScoringService {

    private final LoanProperties properties;

    public LoanScoringService(LoanProperties properties) {
        this.properties = properties;
    }

    /** @return the reasons to reject; empty means approve */
    public List<DecisionReason> assess(boolean kycVerified, BigDecimal amount, boolean hasActiveLoan) {
        List<DecisionReason> reasons = new ArrayList<>();
        if (!kycVerified) {
            reasons.add(DecisionReason.KYC_NOT_VERIFIED);
        }
        if (amount.compareTo(properties.minAmount()) < 0 || amount.compareTo(properties.maxAmount()) > 0) {
            reasons.add(DecisionReason.AMOUNT_OUT_OF_RANGE);
        }
        if (hasActiveLoan) {
            reasons.add(DecisionReason.EXISTING_ACTIVE_LOAN);
        }
        return reasons;
    }

    public Repayment repayment(BigDecimal amount, int termMonths) {
        return Repayment.of(amount, termMonths, properties.monthlyInterestRate());
    }
}
