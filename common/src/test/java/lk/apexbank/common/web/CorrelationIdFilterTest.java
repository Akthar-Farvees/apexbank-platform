package lk.apexbank.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.ServletException;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class CorrelationIdFilterTest {

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    @Test
    void keepsSuppliedIdAndClearsMdcAfterwards() throws Exception {
        assertThat(run("abc-123")).isEqualTo("abc-123");
        assertThat(MDC.get(CorrelationId.MDC_KEY)).isNull();
    }

    @Test
    void createsIdWhenAbsent() throws Exception {
        assertThat(UUID.fromString(run(null))).isNotNull();
    }

    @Test
    void replacesUnsafeId() throws Exception {
        assertThat(run("abc\nFAKE LOG LINE")).doesNotContain("FAKE");
    }

    private String run(String header) throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (header != null) {
            request.addHeader(CorrelationId.HEADER, header);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> seen = new AtomicReference<>();
        filter.doFilter(request, response, (req, res) -> seen.set(MDC.get(CorrelationId.MDC_KEY)));
        assertThat(response.getHeader(CorrelationId.HEADER)).isEqualTo(seen.get());
        return seen.get();
    }
}
