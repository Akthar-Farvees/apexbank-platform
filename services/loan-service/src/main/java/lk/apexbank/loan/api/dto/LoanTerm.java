package lk.apexbank.loan.api.dto;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Within the configured range of loan terms. */
@Documented
@Constraint(validatedBy = LoanTermValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface LoanTerm {

    String message() default "is outside the allowed number of months";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
