package lk.apexbank.payment.api.dto;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Within the configured limits of one transfer. */
@Documented
@Constraint(validatedBy = TransferAmountValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface TransferAmount {

    String message() default "is outside the limits of a transfer";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
