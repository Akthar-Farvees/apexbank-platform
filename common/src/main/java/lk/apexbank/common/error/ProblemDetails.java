package lk.apexbank.common.error;

import lk.apexbank.common.web.CorrelationId;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;

/** Builds RFC 9457 Problem Details carrying {@code errorCode} and {@code correlationId}. */
public final class ProblemDetails {

    private ProblemDetails() {
    }

    public static ProblemDetail of(ErrorCode errorCode, String detail) {
        return decorate(ProblemDetail.forStatusAndDetail(errorCode.status(), detail), errorCode);
    }

    /** Adds the ApexBank extension properties to a problem created by the framework. */
    public static ProblemDetail decorate(ProblemDetail problem, ErrorCode errorCode) {
        problem.setProperty("errorCode", errorCode.name());
        problem.setProperty("correlationId", CorrelationId.currentOrNew());
        return problem;
    }

    /** The code for an error raised by the web framework itself, which only knows the status. */
    public static ErrorCode codeFor(HttpStatusCode status) {
        return switch (status.value()) {
            case 401 -> ErrorCode.UNAUTHENTICATED;
            case 403 -> ErrorCode.FORBIDDEN;
            case 404 -> ErrorCode.NOT_FOUND;
            case 409 -> ErrorCode.CONFLICT;
            case 413 -> ErrorCode.PAYLOAD_TOO_LARGE;
            default -> status.is4xxClientError() ? ErrorCode.VALIDATION_FAILED : ErrorCode.INTERNAL_ERROR;
        };
    }
}
