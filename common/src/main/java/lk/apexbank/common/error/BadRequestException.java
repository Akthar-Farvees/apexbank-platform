package lk.apexbank.common.error;

/** 400 validation failure found outside Bean Validation. */
public class BadRequestException extends ApiException {

    public BadRequestException(String message) {
        super(ErrorCode.VALIDATION_FAILED, message);
    }
}
