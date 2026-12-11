package lk.apexbank.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import lk.apexbank.common.error.ErrorCode;
import lk.apexbank.common.error.ProblemDetails;
import lk.apexbank.common.web.CorrelationId;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import tools.jackson.databind.json.JsonMapper;

/** Writes a Problem Details body from a servlet filter, where no controller advice applies. */
final class ProblemDetailWriter {

    private static final JsonMapper MAPPER = JsonMapper.builder()
            .addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class)
            .build();

    private ProblemDetailWriter() {
    }

    static void write(HttpServletRequest request, HttpServletResponse response, ErrorCode errorCode, String detail)
            throws IOException {
        ProblemDetail problem = ProblemDetails.of(errorCode, detail);
        problem.setInstance(URI.create(request.getRequestURI()));
        response.setStatus(errorCode.status().value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setHeader(CorrelationId.HEADER, (String) problem.getProperties().get("correlationId"));
        response.getOutputStream().write(MAPPER.writeValueAsBytes(problem));
    }
}
