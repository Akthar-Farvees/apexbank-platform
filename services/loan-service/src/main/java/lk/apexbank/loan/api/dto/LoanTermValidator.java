package lk.apexbank.loan.api.dto;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.math.BigDecimal;
import lk.apexbank.loan.config.LoanProperties;

public class LoanTermValidator implements ConstraintValidator<LoanTerm, BigDecimal> {

    private final LoanProperties properties;

    public LoanTermValidator(LoanProperties properties) {
        this.properties = properties;
    }

    @Override
    public boolean isValid(BigDecimal months, ConstraintValidatorContext context) {
        return months == null || months.compareTo(BigDecimal.valueOf(properties.minTermMonths())) >= 0
                && months.compareTo(BigDecimal.valueOf(properties.maxTermMonths())) <= 0;
    }
}
