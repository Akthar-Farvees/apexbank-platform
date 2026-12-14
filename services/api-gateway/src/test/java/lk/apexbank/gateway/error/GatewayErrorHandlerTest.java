package lk.apexbank.gateway.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.ConnectException;
import java.util.concurrent.TimeoutException;
import lk.apexbank.gateway.security.ProblemAccessDeniedHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

class GatewayErrorHandlerTest {

    @ParameterizedTest
    @CsvSource({"404,NOT_FOUND", "413,PAYLOAD_TOO_LARGE", "504,DOWNSTREAM_UNAVAILABLE",
            "503,DOWNSTREAM_UNAVAILABLE", "405,VALIDATION_FAILED", "500,INTERNAL_ERROR"})
    void mapsStatusErrors(int status, ErrorCode expected) {
        assertThat(GatewayErrorHandler.classify(new ResponseStatusException(HttpStatus.valueOf(status))))
                .isEqualTo(expected);
    }

    @Test
    void mapsNetworkAndSizeErrorsThroughTheCauseChain() {
        assertThat(GatewayErrorHandler.classify(new RuntimeException(new ConnectException("refused"))))
                .isEqualTo(ErrorCode.DOWNSTREAM_UNAVAILABLE);
        assertThat(GatewayErrorHandler.classify(new TimeoutException()))
                .isEqualTo(ErrorCode.DOWNSTREAM_UNAVAILABLE);
        assertThat(GatewayErrorHandler.classify(new RuntimeException(new DataBufferLimitException("big"))))
                .isEqualTo(ErrorCode.PAYLOAD_TOO_LARGE);
        assertThat(GatewayErrorHandler.classify(new IllegalStateException())).isEqualTo(ErrorCode.INTERNAL_ERROR);
    }

    @Test
    void hidesDetailsOfUnexpectedErrors() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/x"));

        new GatewayErrorHandler().handle(exchange, new IllegalStateException("secret detail")).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(exchange.getResponse().getBodyAsString().block())
                .contains("INTERNAL_ERROR").doesNotContain("secret detail");
    }

    /** No route rule can produce a 403 yet, so the handler is checked directly. */
    @Test
    void writesAccessDeniedAsProblemDetail() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/x"));

        new ProblemAccessDeniedHandler().handle(exchange, new AccessDeniedException("why")).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(exchange.getResponse().getBodyAsString().block())
                .contains("\"errorCode\":\"FORBIDDEN\"", "\"correlationId\"").doesNotContain("why");
    }
}
