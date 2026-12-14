package lk.apexbank.common.security;

import static lk.apexbank.common.testapp.TestJwts.token;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import lk.apexbank.common.testapp.TestApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

/** Nothing listens on port 1, so the signing keys cannot be fetched. */
@SpringBootTest(classes = TestApplication.class,
        properties = "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://127.0.0.1:1/jwks.json")
@AutoConfigureMockMvc
class SigningKeysUnavailableTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void answers503ProblemDetail() throws Exception {
        mvc.perform(get("/api/v1/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(UUID.randomUUID().toString()))
                        .header("X-Correlation-Id", "corr-503"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.errorCode").value("DOWNSTREAM_UNAVAILABLE"))
                .andExpect(jsonPath("$.correlationId").value("corr-503"));
    }
}
