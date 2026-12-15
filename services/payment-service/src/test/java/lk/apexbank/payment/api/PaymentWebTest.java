package lk.apexbank.payment.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lk.apexbank.common.config.CommonSecurityAutoConfiguration;
import lk.apexbank.common.config.CommonWebAutoConfiguration;
import lk.apexbank.common.error.ConflictException;
import lk.apexbank.payment.config.PaymentProperties;
import lk.apexbank.payment.domain.Disbursement;
import lk.apexbank.payment.domain.DisbursementService;
import lk.apexbank.payment.domain.Payment;
import lk.apexbank.payment.domain.PaymentService;
import lk.apexbank.payment.domain.WalletService;
import lk.apexbank.payment.security.PaymentSecurityConfig;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest
@ImportAutoConfiguration({CommonSecurityAutoConfiguration.class, CommonWebAutoConfiguration.class})
@Import(PaymentSecurityConfig.class)
@EnableConfigurationProperties(PaymentProperties.class)
class PaymentWebTest {

    private static final UUID ME = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();
    private static final UUID ID = UUID.randomUUID();
    private static final Instant WHEN = Instant.parse("2026-12-10T09:30:00Z");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PaymentService payments;

    @MockitoBean
    private DisbursementService disbursements;

    @MockitoBean
    private WalletService wallets;

    @Test
    void createsAPayment() throws Exception {
        when(payments.transfer(ME, "k", OTHER, new BigDecimal("5.00"), null)).thenReturn(
                new Payment(ID, ME, OTHER, new BigDecimal("5.00"), "LKR", null, "COMPLETED", WHEN));

        send(payment("5.00").with(user()))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/payments/" + ID))
                .andExpect(jsonPath("$.paymentId").value(ID.toString()))
                .andExpect(jsonPath("$.note").doesNotExist());
    }

    @Test
    void namesTheFieldThatIsWrong() throws Exception {
        problem(send(payment("200000.01").with(user())), 400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.fieldErrors[0].field").value("amount"));
        problem(send(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON)
                .content("{}").with(user())), 400, "IDEMPOTENCY_KEY_REQUIRED");
        verifyNoInteractions(payments);
    }

    @Test
    void reportsABusyWalletAsAConflict() throws Exception {
        when(payments.transfer(any(), any(), any(), any(), any())).thenThrow(new ConflictException("busy"));

        problem(send(payment("5.00").with(user())), 409, "CONFLICT");
    }

    @Test
    void requiresAUserOnThePublicApi() throws Exception {
        for (MockHttpServletRequestBuilder request : List.of(payment("5.00"), get("/api/v1/wallets/me"),
                get("/api/v1/wallets/me/transactions"), get("/api/v1/payments/" + ID))) {
            problem(send(request), 401, "UNAUTHENTICATED");
        }
        problem(send(get("/api/v1/wallets/me").with(service("payments:disburse"))), 401, "UNAUTHENTICATED");
        verifyNoInteractions(payments, wallets);
    }

    @Test
    void boundsThePageOfHistory() throws Exception {
        when(wallets.history(ME, 0, 20)).thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        send(get("/api/v1/wallets/me/transactions").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(20));
        for (String query : List.of("?page=-1", "?size=0", "?size=101", "?page=99999999", "?page=x")) {
            problem(send(get("/api/v1/wallets/me/transactions" + query).with(user())), 400, "VALIDATION_FAILED");
        }
    }

    @Test
    void disbursesOnlyForAServiceWithTheScope() throws Exception {
        when(disbursements.disburse("k", ID, ME, new BigDecimal("5.00"))).thenReturn(
                new Disbursement(ID, ID, ME, new BigDecimal("5.00"), "LKR", "COMPLETED", WHEN));

        send(disbursement(ME).with(service("payments:disburse"))).andExpect(status().isCreated());
        // The customer's own token
        problem(send(disbursement(ME).with(user())), 403, "FORBIDDEN");
        problem(send(disbursement(ME).with(service("notifications:send"))), 403, "FORBIDDEN");
        problem(send(disbursement(ME)), 401, "UNAUTHENTICATED");
    }

    private static MockHttpServletRequestBuilder payment(String amount) {
        return post("/api/v1/payments").header("Idempotency-Key", "k").contentType(MediaType.APPLICATION_JSON)
                .content("{\"recipientCustomerId\":\"%s\",\"amount\":%s,\"currency\":\"LKR\"}"
                        .formatted(OTHER, amount));
    }

    private static MockHttpServletRequestBuilder disbursement(UUID customer) {
        return post("/internal/v1/disbursements").header("Idempotency-Key", "k")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loanId\":\"%s\",\"customerId\":\"%s\",\"amount\":5.00,\"currency\":\"LKR\"}"
                        .formatted(ID, customer));
    }

    private static RequestPostProcessor user() {
        return jwt().jwt(token -> token.subject(ME.toString()));
    }

    private static RequestPostProcessor service(String scope) {
        return jwt().jwt(token -> token.subject("svc:loan-service"))
                .authorities(new SimpleGrantedAuthority("SCOPE_" + scope));
    }

    private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request);
    }

    private static ResultActions problem(ResultActions actions, int statusCode, String errorCode) throws Exception {
        return actions.andExpect(status().is(statusCode)).andExpect(jsonPath("$.errorCode").value(errorCode));
    }

    @Test
    void apiDescriptionIsRefusedWithoutATokenWhileDocsAreOff() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isUnauthorized());
    }

    /** The JSON description is opened to the local profile only; there is no Swagger UI to open any more. */
    @Nested
    @TestPropertySource(properties = "springdoc.api-docs.enabled=true")
    class ApiDocsEnabled {

        @Test
        void letsTheApiDescriptionThroughWithoutATokenWhenEnabled() throws Exception {
            // No springdoc controller in a web slice, so a request that gets past security is a 404, not a 401.
            mvc.perform(get("/v3/api-docs")).andExpect(status().isNotFound());
        }

        @Test
        void stillRefusesTheRemovedSwaggerUiAndOtherPaths() throws Exception {
            mvc.perform(get("/swagger-ui.html")).andExpect(status().isUnauthorized());
            mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isUnauthorized());
        }
    }
}

