package lk.apexbank.common.error;

/** 403 authenticated but not allowed. */
public class ForbiddenException extends ApiException {

    public ForbiddenException(String message) {
        super(ErrorCode.FORBIDDEN, message);
    }
}
