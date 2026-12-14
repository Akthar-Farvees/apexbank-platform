package lk.apexbank.customer.api;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;
import lk.apexbank.common.config.CommonSecurityAutoConfiguration;
import lk.apexbank.common.config.CommonWebAutoConfiguration;
import lk.apexbank.common.error.NotFoundException;
import lk.apexbank.customer.domain.Customer;
import lk.apexbank.customer.domain.CustomerService;
import lk.apexbank.customer.domain.DocumentType;
import lk.apexbank.customer.domain.KycStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest
@ImportAutoConfiguration({CommonSecurityAutoConfiguration.class, CommonWebAutoConfiguration.class})
class CustomerWebTest {

    private static final UUID ME = UUID.randomUUID();
    private static final String PROFILE = """
            {"fullName":"Nimal Perera","phone":"+94771234567","nic":"912345678V","address":"Nugegoda"}""";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CustomerService customers;

    @Test
    void savesAndReturnsTheCallersOwnProfile() throws Exception {
        Customer customer = customer();
        when(customers.saveProfile(ME, "Nimal Perera", "+94771234567", "912345678V", "Nugegoda"))
                .thenReturn(customer);
        when(customers.profile(ME)).thenReturn(customer);

        for (var request : new MockHttpServletRequestBuilder[] {save(PROFILE), get("/api/v1/customers/me")}) {
            send(request.with(user(ME.toString())))
                    .andExpect(status().isOk())
                    .andExpect(content().json("""
                            {"customerId":"%s","fullName":"Nimal Perera","phone":"+94771234567",
                             "nic":"912345678V","address":"Nugegoda","kycStatus":"NOT_SUBMITTED"}"""
                            .formatted(ME)));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"fullName\":\" \",\"phone\":\"+94771234567\",\"nic\":\"912345678V\",\"address\":\"a\"}",
            "{\"fullName\":\"a\",\"phone\":\"0771234567\",\"nic\":\"912345678V\",\"address\":\"a\"}",
            "{\"fullName\":\"a\",\"phone\":\"+9477123456\",\"nic\":\"912345678V\",\"address\":\"a\"}",
            "{\"fullName\":\"a\",\"phone\":\"+94771234567\",\"nic\":\"91234567V\",\"address\":\"a\"}",
            "{\"fullName\":\"a\",\"phone\":\"+94771234567\",\"nic\":\"912345678V\",\"address\":\"\"}",
            "{\"fullName\":\"a\\u0000\",\"phone\":\"+94771234567\",\"nic\":\"912345678V\",\"address\":\"a\"}",
            "{\"fullName\":\"a\",\"phone\":\"+94771234567\",\"nic\":\"912345678V\",\"address\":\"a\",\"kycStatus\":\"VERIFIED\"}",
            "not json"})
    void rejectsAnInvalidProfile(String body) throws Exception {
        problem(send(save(body).with(user(ME.toString()))), 400, "VALIDATION_FAILED");
        verifyNoInteractions(customers);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"documentType\":\"DRIVING_LICENCE\",\"documentNumber\":\"1\"}",
            "{\"documentType\":0,\"documentNumber\":\"912345678V\"}",
            "{\"documentType\":\"NIC\",\"documentNumber\":\"\"}",
            "{\"documentType\":\"NIC\",\"documentNumber\":\"123456789012345678901\"}",
            "{\"documentType\":\"NIC\",\"documentNumber\":\"1\",\"extra\":1}"})
    void rejectsAnInvalidKycRequest(String body) throws Exception {
        problem(send(kyc(body).with(user(ME.toString()))), 400, "VALIDATION_FAILED");
        verifyNoInteractions(customers);
    }

    @Test
    void reportsARejectedDocumentAsSuccess() throws Exception {
        Customer customer = customer();
        customer.recordKyc(KycStatus.REJECTED, Instant.now());
        when(customers.submitKyc(ME, DocumentType.PASSPORT, "N1234567")).thenReturn(customer);

        send(kyc("{\"documentType\":\"PASSPORT\",\"documentNumber\":\"N1234567\"}").with(user(ME.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kycStatus").value("REJECTED"));
    }

    @Test
    void reportsKycWithoutAProfileAsNotFound() throws Exception {
        when(customers.submitKyc(ME, DocumentType.NIC, "912345678V"))
                .thenThrow(new NotFoundException("Customer profile not found"));

        problem(send(kyc("{\"documentType\":\"NIC\",\"documentNumber\":\"912345678V\"}").with(user(ME.toString()))),
                404, "NOT_FOUND");
    }

    @Test
    void requiresAToken() throws Exception {
        for (var request : new MockHttpServletRequestBuilder[] {
                get("/api/v1/customers/me"), save(PROFILE), kyc("{}"), get("/internal/v1/customers/" + ME)}) {
            problem(send(request), 401, "UNAUTHENTICATED");
        }
        verifyNoInteractions(customers);
    }

    @Test
    void refusesServiceTokensOnThePublicApi() throws Exception {
        problem(send(get("/api/v1/customers/me").with(user("svc:loan-service"))), 401, "UNAUTHENTICATED");
        verifyNoInteractions(customers);
    }

    @Test
    void givesTheOwnerASummaryWithoutContactDetails() throws Exception {
        when(customers.profile(ME)).thenReturn(customer());

        send(get("/internal/v1/customers/" + ME).with(user(ME.toString())))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"customerId":"%s","fullName":"Nimal Perera","kycStatus":"NOT_SUBMITTED"}""".formatted(ME),
                        org.springframework.test.json.JsonCompareMode.STRICT));
    }

    @Test
    void forbidsAnotherCustomersSummaryAndServiceTokens() throws Exception {
        problem(send(get("/internal/v1/customers/" + UUID.randomUUID()).with(user(ME.toString()))),
                403, "FORBIDDEN");
        problem(send(get("/internal/v1/customers/" + ME).with(jwt().jwt(t -> t.subject("svc:loan-service")
                .claim("scope", "payments:disburse notifications:send")))), 403, "FORBIDDEN");
        verifyNoInteractions(customers);
    }

    @Test
    void rejectsAMalformedCustomerId() throws Exception {
        problem(send(get("/internal/v1/customers/abc").with(user(ME.toString()))), 400, "VALIDATION_FAILED");
    }

    private static Customer customer() {
        return new Customer(ME, "Nimal Perera", "+94771234567", "912345678V", "Nugegoda", Instant.now());
    }

    private static RequestPostProcessor user(String subject) {
        return jwt().jwt(token -> token.subject(subject));
    }

    private static MockHttpServletRequestBuilder save(String body) {
        return put("/api/v1/customers/me").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder kyc(String body) {
        return post("/api/v1/customers/me/kyc").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request);
    }

    private static void problem(ResultActions result, int status, String errorCode) throws Exception {
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value(errorCode))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }
}
