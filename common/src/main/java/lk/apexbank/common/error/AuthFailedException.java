package lk.apexbank.common.error;

/** 401 failed login or wrong client credentials. */
public class AuthFailedException extends ApiException {

    public AuthFailedException(String message) {
        super(ErrorCode.AUTH_FAILED, message);
    }
}
