package lk.apexbank.common.error;

/** 503 a downstream service failed or timed out. The cause is logged, never sent to the client. */
public class DownstreamUnavailableException extends ApiException {

    public DownstreamUnavailableException(String message, Throwable cause) {
        super(ErrorCode.DOWNSTREAM_UNAVAILABLE, message, cause);
    }
}
