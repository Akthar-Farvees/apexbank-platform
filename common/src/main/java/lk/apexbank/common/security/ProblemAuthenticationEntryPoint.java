package lk.apexbank.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lk.apexbank.common.error.ErrorCode;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

/** 401 as Problem Details. The reason a credential was refused is not disclosed. */
public class ProblemAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ErrorCode errorCode;
    private final String detail;
    private final String challenge;

    /** For bearer tokens: {@code UNAUTHENTICATED}. */
    public ProblemAuthenticationEntryPoint() {
        this(ErrorCode.UNAUTHENTICATED, "Authentication is required", "Bearer");
    }

    /**
     * For other schemes, for example wrong client credentials.
     *
     * @param challenge value of the {@code WWW-Authenticate} header
     */
    public ProblemAuthenticationEntryPoint(ErrorCode errorCode, String detail, String challenge) {
        this.errorCode = errorCode;
        this.detail = detail;
        this.challenge = challenge;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException authException) throws IOException {
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, challenge);
        ProblemDetailWriter.write(request, response, errorCode, detail);
    }
}
