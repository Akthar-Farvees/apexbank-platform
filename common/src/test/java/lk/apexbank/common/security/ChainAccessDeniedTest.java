package lk.apexbank.common.security;

import static lk.apexbank.common.testapp.TestJwts.token;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import lk.apexbank.common.testapp.TestApplication;
import lk.apexbank.common.testapp.TestJwts;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** A service with its own filter chain, as services with scope rules will have. */
@SpringBootTest(classes = TestApplication.class)
@AutoConfigureMockMvc
@Import(ChainAccessDeniedTest.OwnChain.class)
class ChainAccessDeniedTest {

    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebSecurity
    static class OwnChain {

        @Bean
        SecurityFilterChain chain(HttpSecurity http, ResourceServerSecurity security) throws Exception {
            return security.apply(http)
                    .authorizeHttpRequests(requests -> requests
                            .requestMatchers("/internal/**").hasAuthority("SCOPE_notifications:send")
                            .anyRequest().authenticated())
                    .build();
        }
    }

    @Autowired
    private MockMvc mvc;

    @DynamicPropertySource
    static void keys(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.public-key-location", TestJwts::publicKeyLocation);
    }

    @Test
    void springSecurity403FromFilterChainIsProblemDetail() throws Exception {
        mvc.perform(get("/internal/v1/whoami")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(UUID.randomUUID().toString()))
                        .header("X-Correlation-Id", "corr-403"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"))
                .andExpect(jsonPath("$.correlationId").value("corr-403"));
    }

    @Test
    void mapsScopeClaimToAuthority() throws Exception {
        mvc.perform(get("/internal/v1/whoami")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token("svc:payment-service")))
                .andExpect(status().isOk());
    }
}
