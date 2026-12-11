package lk.apexbank.common.error;

/** 422 business rule violation, for example {@code INSUFFICIENT_FUNDS}. */
public class BusinessRuleException extends ApiException {

    public BusinessRuleException(ErrorCode errorCode, String message) {
        super(errorCode, message);
        if (errorCode.status().value() != 422) {
            throw new IllegalArgumentException(errorCode + " is not a 422 business rule code");
        }
    }
}
