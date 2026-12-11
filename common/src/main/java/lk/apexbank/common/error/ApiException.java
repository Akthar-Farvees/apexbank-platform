package lk.apexbank.common.error;

/**
 * Base class of expected failures. The message is sent to the client as the problem {@code detail},
 * so it must never contain secrets or personal data.
 */
public abstract class ApiException extends RuntimeException {

    private final ErrorCode errorCode;

    protected ApiException(ErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    protected ApiException(ErrorCode errorCode, String message) {
        this(errorCode, message, null);
    }

    public ErrorCode errorCode() {
        return errorCode;
    }
}
