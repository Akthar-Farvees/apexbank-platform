package lk.apexbank.identity.api.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class MinCharactersValidator implements ConstraintValidator<MinCharacters, String> {

    private int minimum;

    @Override
    public void initialize(MinCharacters annotation) {
        this.minimum = annotation.value();
    }

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        return value == null || value.codePointCount(0, value.length()) >= minimum;
    }
}
