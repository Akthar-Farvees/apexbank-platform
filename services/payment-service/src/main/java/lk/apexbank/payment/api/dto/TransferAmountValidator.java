package lk.apexbank.payment.api.dto;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.math.BigDecimal;
import lk.apexbank.payment.config.PaymentProperties;

public class TransferAmountValidator implements ConstraintValidator<TransferAmount, BigDecimal> {

    private final PaymentProperties.Transfer limits;

    public TransferAmountValidator(PaymentProperties properties) {
        this.limits = properties.transfer();
    }

    @Override
    public boolean isValid(BigDecimal amount, ConstraintValidatorContext context) {
        return amount == null
                || amount.compareTo(limits.minAmount()) >= 0 && amount.compareTo(limits.maxAmount()) <= 0;
    }
}
