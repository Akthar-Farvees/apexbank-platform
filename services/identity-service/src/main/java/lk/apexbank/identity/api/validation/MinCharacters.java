package lk.apexbank.identity.api.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Counts characters as OpenAPI does (code points), so an emoji counts once, not twice. */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = MinCharactersValidator.class)
public @interface MinCharacters {

    int value();

    String message() default "must have at least {value} characters";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
