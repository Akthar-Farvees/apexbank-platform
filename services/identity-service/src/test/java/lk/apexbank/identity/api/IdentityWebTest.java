package lk.apexbank.identity.api;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import lk.apexbank.common.config.CommonSecurityAutoConfiguration;
import lk.apexbank.common.config.CommonWebAutoConfiguration;
import lk.apexbank.common.error.AuthFailedException;
import lk.apexbank.common.error.ConflictException;
import lk.apexbank.identity.config.IdentityConfig;
import lk.apexbank.identity.config.JwtProperties;
import lk.apexbank.identity.config.ServiceClientProperties;
import lk.apexbank.identity.domain.IssuedToken;
import lk.apexbank.identity.domain.LoginService;
import lk.apexbank.identity.domain.RegistrationService;
import lk.apexbank.identity.domain.TokenService;
import lk.apexbank.identity.security.IdentitySecurityConfig;
import lk.apexbank.identity.security.JwtKeyProvider;
import lk.apexbank.identity.security.ServiceClientRegistry;
import lk.apexbank.identity.support.TestKeys;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest
@ImportAutoConfiguration({CommonSecurityAutoConfiguration.class, CommonWebAutoConfiguration.class})
@Import({IdentitySecurityConfig.class, IdentityConfig.class, JwtKeyProvider.class, ServiceClientRegistry.class})
@EnableConfigurationProperties({JwtProperties.class, ServiceClientProperties.class})
class IdentityWebTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private RegistrationService registration;

    @MockitoBean
    private LoginService login;

    @MockitoBean
    private TokenService tokens;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestKeys.register(registry);
    }

    @Test
    void registersWithoutALocationHeader() throws Exception {
        UUID id = UUID.randomUUID();
        when(registration.register("a@example.com", "Abcdefghi1", "Nimal")).thenReturn(id);

        register("{\"email\":\"a@example.com\",\"password\":\"Abcdefghi1\",\"fullName\":\"Nimal\"}")
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.userId").value(id.toString()));
    }

    @Test
    void returns400WithFieldErrors() throws Exception {
        register("{\"email\":\"nope\",\"password\":\"short\",\"fullName\":\"\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='password')]").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='email')]").isNotEmpty());
        verifyNoInteractions(registration);
    }

    @Test
    void rejectsUnknownProperties() throws Exception {
        register("{\"email\":\"a@example.com\",\"password\":\"Abcdefghi1\",\"fullName\":\"N\",\"roles\":\"ADMIN\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
        verifyNoInteractions(registration);
    }

    @Test
    void returns409ForADuplicateEmail() throws Exception {
        when(registration.register(anyString(), anyString(), anyString())).thenThrow(new ConflictException("dup"));

        register("{\"email\":\"a@example.com\",\"password\":\"Abcdefghi1\",\"fullName\":\"N\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CONFLICT"));
    }

    @Test
    void returnsTheTokenResponse() throws Exception {
        when(login.login("a@example.com", "pw")).thenReturn(new IssuedToken("jwt", 900));

        login()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("jwt"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900));
    }

    @Test
    void returns401AuthFailedForBadCredentials() throws Exception {
        when(login.login(anyString(), anyString())).thenThrow(new AuthFailedException("Invalid email or password"));

        login().andExpect(status().isUnauthorized()).andExpect(jsonPath("$.errorCode").value("AUTH_FAILED"));
    }

    @Test
    void publishesOnlyPublicKeyFields() throws Exception {
        mvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[0].kid").value(TestKeys.KEY_ID))
                .andExpect(jsonPath("$.keys[0].kty").value("RSA"))
                .andExpect(jsonPath("$.keys[0].use").value("sig"))
                .andExpect(jsonPath("$.keys[0].alg").value("RS256"))
                .andExpect(jsonPath("$.keys[0].d").doesNotExist())
                .andExpect(jsonPath("$.keys[0].p").doesNotExist());
    }

    @Test
    void issuesAServiceTokenForValidClientCredentials() throws Exception {
        when(tokens.serviceToken(anyString(), anyList())).thenReturn(new IssuedToken("svc-jwt", 300));

        mvc.perform(serviceToken().with(httpBasic("loan-service", TestKeys.LOAN_SECRET)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("svc-jwt"))
                .andExpect(jsonPath("$.expiresIn").value(300));
    }

    @Test
    void returns401AuthFailedForWrongOrMissingClientCredentials() throws Exception {
        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[] {
                serviceToken().with(httpBasic("loan-service", TestKeys.PAYMENT_SECRET)),
                serviceToken().with(httpBasic("unknown-service", TestKeys.LOAN_SECRET)),
                serviceToken().with(httpBasic("loan-service", "x".repeat(100))),
                serviceToken().header("Authorization", "Basic !!!"),
                serviceToken().header("Authorization", "Bearer some.user.token"),
                serviceToken()}) {
            mvc.perform(request)
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string("WWW-Authenticate", "Basic realm=\"apexbank-internal\""))
                    .andExpect(jsonPath("$.errorCode").value("AUTH_FAILED"))
                    .andExpect(jsonPath("$.correlationId").isNotEmpty());
        }
        verifyNoInteractions(tokens);
    }

    @Test
    void requiresAuthenticationForEverythingElse() throws Exception {
        mvc.perform(get("/api/v1/auth/anything"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHENTICATED"));
    }

    private ResultActions register(String body) throws Exception {
        return mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions login() throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"a@example.com\",\"password\":\"pw\"}"));
    }

    private static MockHttpServletRequestBuilder serviceToken() {
        return post("/internal/v1/service-tokens");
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

