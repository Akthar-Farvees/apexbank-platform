package lk.apexbank.common.security;

import static lk.apexbank.common.testapp.TestJwts.token;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import lk.apexbank.common.testapp.TestApplication;
import lk.apexbank.common.testapp.TestJwts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The default filter chain a service gets by depending on {@code common}, with really signed JWTs. */
@SpringBootTest(classes = TestApplication.class)
@AutoConfigureMockMvc
class ResourceServerSecurityTest {

    private static final String USER = UUID.randomUUID().toString();

    @Autowired
    private MockMvc mvc;

    @DynamicPropertySource
    static void keys(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.public-key-location", TestJwts::publicKeyLocation);
    }

    @Test
    void acceptsUserTokenOnPublicApi() throws Exception {
        mvc.perform(bearer(get("/api/v1/me"), token(USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(USER))
                .andExpect(jsonPath("$.roles[0]").value("CUSTOMER"));
    }

    @Test
    void rejectsServiceTokenOnPublicApiWithProblemDetail() throws Exception {
        expectUnauthenticated(mvc.perform(bearer(get("/api/v1/me"), token("svc:loan-service"))
                .header("X-Correlation-Id", "corr-123")))
                .andExpect(header().string("X-Correlation-Id", "corr-123"))
                .andExpect(jsonPath("$.correlationId").value("corr-123"))
                .andExpect(jsonPath("$.instance").value("/api/v1/me"));
    }

    @Test
    void rejectsServiceTokenOnPercentEncodedPublicPath() throws Exception {
        expectUnauthenticated(mvc.perform(bearer(get(URI.create("/api/%761/me")), token("svc:loan-service"))));
    }

    @Test
    void acceptsServiceTokenOnInternalApi() throws Exception {
        mvc.perform(bearer(get("/internal/v1/whoami"), token("svc:loan-service")))
                .andExpect(status().isOk())
                .andExpect(content().string("svc:loan-service"));
    }

    @Test
    void springSecurity401IsProblemDetailWhenTokenMissing() throws Exception {
        expectUnauthenticated(mvc.perform(get("/api/v1/me")))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }

    @Test
    void springSecurity401IsProblemDetailWhenTokenMalformed() throws Exception {
        expectUnauthenticated(mvc.perform(bearer(get("/api/v1/me"), "not-a-jwt")))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"issuer", "audience", "expired", "no-expiry"})
    void rejectsInvalidClaims(String fault) throws Exception {
        String invalid = token(USER, claims -> {
            switch (fault) {
                case "issuer" -> claims.issuer("someone-else");
                case "audience" -> claims.audience(List.of("another-api"));
                case "expired" -> claims.expirationTime(Date.from(Instant.now().minusSeconds(600)));
                default -> claims.expirationTime(null);
            }
        });

        expectUnauthenticated(mvc.perform(bearer(get("/api/v1/me"), invalid)));
    }

    @Test
    void forbidsAccessToAnotherCustomersResource() throws Exception {
        mvc.perform(bearer(get("/api/v1/owned/" + UUID.randomUUID()), token(USER)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"));
        mvc.perform(bearer(get("/api/v1/owned/" + USER), token(USER)))
                .andExpect(status().isOk());
    }

    private static MockHttpServletRequestBuilder bearer(MockHttpServletRequestBuilder request, String token) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private static ResultActions expectUnauthenticated(ResultActions result) throws Exception {
        return result.andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.errorCode").value("UNAUTHENTICATED"));
    }
}
