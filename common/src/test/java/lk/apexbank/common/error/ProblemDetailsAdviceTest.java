package lk.apexbank.common.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validation;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.UUID;
import lk.apexbank.common.testapp.TestApplication;
import lk.apexbank.common.testapp.TestJwts;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(classes = TestApplication.class)
@AutoConfigureMockMvc
class ProblemDetailsAdviceTest {

    record Named(@NotBlank String name) {
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private RestClient.Builder restClientBuilder;

    @Autowired
    private JsonMapper jsonMapper;

    @DynamicPropertySource
    static void keys(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.public-key-location", TestJwts::publicKeyLocation);
    }

    @Test
    void reportsBeanValidationErrorsPerField() throws Exception {
        problem(items("{\"name\":\"\"}"), 400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.fieldErrors[0].field").value("name"))
                .andExpect(jsonPath("$.fieldErrors[0].message").isNotEmpty());
    }

    @Test
    void reportsRequestParameterValidationErrors() throws Exception {
        problem(get("/api/v1/items?size=0"), 400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.fieldErrors[0].field").value("size"));
    }

    @Test
    void rejectsUnknownJsonProperties() throws Exception {
        problem(items("{\"name\":\"a\",\"admin\":true}"), 400, "VALIDATION_FAILED");
    }

    @Test
    void stillReadsUnknownPropertiesInResponsesFromOtherServices() {
        RestClient.Builder builder = restClientBuilder.baseUrl("http://other");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://other/thing"))
                .andRespond(withSuccess("{\"name\":\"a\",\"addedLater\":1}", MediaType.APPLICATION_JSON));

        assertThat(builder.build().get().uri("/thing").retrieve().body(Named.class).name()).isEqualTo("a");
        assertThat(jsonMapper.readValue("{\"name\":\"a\",\"addedLater\":1}", Named.class).name()).isEqualTo("a");
    }

    @Test
    void doesNotEchoMalformedJson() throws Exception {
        problem(items("{\"name\": zzz-echo"), 400, "VALIDATION_FAILED")
                .andExpect(content().string(not(containsString("zzz-echo"))))
                .andExpect(jsonPath("$.detail").value("Malformed request body"));
    }

    @Test
    void requiresIdempotencyKey() throws Exception {
        problem(post("/api/v1/items").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"a\"}"),
                400, "IDEMPOTENCY_KEY_REQUIRED");
    }

    @Test
    void reportsOtherMissingHeaderAsValidationFailure() throws Exception {
        problem(get("/api/v1/header"), 400, "VALIDATION_FAILED");
    }

    @Test
    void keepsFrameworkStatusCodes() throws Exception {
        problem(get("/api/v1/nothing-here"), 404, "NOT_FOUND");
        problem(put("/api/v1/items"), 405, "VALIDATION_FAILED");
    }

    @Test
    void mapsApiExceptionsToTheirStatus() throws Exception {
        problem(get("/api/v1/fail/business"), 422, "INSUFFICIENT_FUNDS")
                .andExpect(jsonPath("$.detail").value("Not enough funds"));
        problem(get("/api/v1/fail/downstream"), 503, "DOWNSTREAM_UNAVAILABLE")
                .andExpect(content().string(not(containsString("internal-host"))));
    }

    @Test
    void mapsAccessDeniedFromHandlerToForbidden() throws Exception {
        problem(get("/api/v1/fail/denied"), 403, "FORBIDDEN");
    }

    @Test
    void hidesDetailsOfUnexpectedErrors() throws Exception {
        problem(get("/api/v1/fail/boom"), 500, "INTERNAL_ERROR")
                .andExpect(content().string(not(containsString("secret internal detail"))));
    }

    @Test
    void handlesExceptionsRaisedOutsideAController() {
        ProblemDetailsAdvice advice = new ProblemDetailsAdvice();
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var violations = factory.getValidator().validate(new Named(""));
            var response = advice.handleConstraints(new ConstraintViolationException(violations));
            assertThat(response.getBody().getProperties().get("fieldErrors"))
                    .asInstanceOf(InstanceOfAssertFactories.LIST)
                    .extracting("field").containsExactly("name");
        }
        // No authentication: method security's denial and authentication failures are both 401.
        assertThat(advice.handleAccessDenied(new AccessDeniedException("no")).getStatusCode().value())
                .isEqualTo(401);
        assertThat(advice.handleAuthentication(new BadCredentialsException("no")).getStatusCode().value())
                .isEqualTo(401);
    }

    @Test
    void rejectsNonBusinessCodeInBusinessRuleException() {
        assertThatThrownBy(() -> new BusinessRuleException(ErrorCode.NOT_FOUND, "x"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void everyApiExceptionCarriesItsStatus() {
        List<ApiException> exceptions = List.of(new BadRequestException("x"), new AuthFailedException("x"),
                new UnauthenticatedException("x"), new ForbiddenException("x"), new NotFoundException("x"),
                new ConflictException("x"));

        assertThat(exceptions).extracting(e -> e.errorCode().status().value())
                .containsExactly(400, 401, 401, 403, 404, 409);
    }

    private static MockHttpServletRequestBuilder items(String body) {
        return post("/api/v1/items").header("Idempotency-Key", "k1")
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private ResultActions problem(MockHttpServletRequestBuilder request, int status, String code) throws Exception {
        return mvc.perform(request.with(jwt().jwt(token -> token.subject(UUID.randomUUID().toString()))))
                .andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.errorCode").value(code))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }
}
