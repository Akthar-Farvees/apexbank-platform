package lk.apexbank.loan.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import lk.apexbank.common.config.CommonSecurityAutoConfiguration;
import lk.apexbank.common.config.CommonWebAutoConfiguration;
import lk.apexbank.common.error.DownstreamUnavailableException;
import lk.apexbank.common.error.ForbiddenException;
import lk.apexbank.loan.config.LoanProperties;
import lk.apexbank.loan.domain.LoanService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest
@ImportAutoConfiguration({CommonSecurityAutoConfiguration.class, CommonWebAutoConfiguration.class})
@EnableConfigurationProperties(LoanProperties.class)
class LoanWebTest {

    private static final UUID ME = UUID.randomUUID();

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private LoanService loans;

    @Test
    void namesTheFieldThatIsWrong() throws Exception {
        problem(mvc.perform(application("50000", "25").with(user())), 400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.fieldErrors[0].field").value("termMonths"));
        verifyNoInteractions(loans);
    }

    @Test
    void reportsAnUnavailableDependencyAs503() throws Exception {
        when(loans.apply(any(), any(), any())).thenThrow(new DownstreamUnavailableException("down", null));

        problem(mvc.perform(application("50000", "6").with(user())), 503, "DOWNSTREAM_UNAVAILABLE");
    }

    @Test
    void reportsSomeoneElsesLoanAs403() throws Exception {
        UUID id = UUID.randomUUID();
        when(loans.get(id, ME)).thenThrow(new ForbiddenException("no"));

        problem(mvc.perform(get("/api/v1/loans/" + id).with(user())), 403, "FORBIDDEN");
    }

    @Test
    void requiresAUser() throws Exception {
        RequestPostProcessor service = jwt().jwt(token -> token.subject("svc:loan-service"));
        for (MockHttpServletRequestBuilder request : List.of(application("50000", "6"), get("/api/v1/loans"),
                get("/api/v1/loans/" + UUID.randomUUID()))) {
            problem(mvc.perform(request), 401, "UNAUTHENTICATED");
        }
        problem(mvc.perform(get("/api/v1/loans").with(service)), 401, "UNAUTHENTICATED");
        verifyNoInteractions(loans);
    }

    private static MockHttpServletRequestBuilder application(String amount, String term) {
        return post("/api/v1/loans").header("Idempotency-Key", "k").contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":%s,\"termMonths\":%s,\"purpose\":\"p\"}".formatted(amount, term));
    }

    private static RequestPostProcessor user() {
        return jwt().jwt(token -> token.subject(ME.toString()));
    }

    private static ResultActions problem(ResultActions actions, int statusCode, String errorCode) throws Exception {
        return actions.andExpect(status().is(statusCode)).andExpect(jsonPath("$.errorCode").value(errorCode));
    }
}
