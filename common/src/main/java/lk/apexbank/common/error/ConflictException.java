package lk.apexbank.common.error;

/** 409 conflicting state. */
public class ConflictException extends ApiException {

    public ConflictException(String message) {
        super(ErrorCode.CONFLICT, message);
    }
}
