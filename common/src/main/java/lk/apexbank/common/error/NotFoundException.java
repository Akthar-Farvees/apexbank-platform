package lk.apexbank.common.error;

/** 404 resource does not exist. */
public class NotFoundException extends ApiException {

    public NotFoundException(String message) {
        super(ErrorCode.NOT_FOUND, message);
    }
}
