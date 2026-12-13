package lk.apexbank.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import lk.apexbank.identity.support.TestKeys;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class IdentityApplicationIT {

    private static final String PASSWORD = "Correct-horse-1";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16.16-alpine3.24");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JwtDecoder ownDecoder;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestKeys.register(registry);
    }

    @Test
    void registerThenLoginGivesATokenThatVerifiesAgainstTheJwks() throws Exception {
        String email = newEmail();
        String userId = register(email.toUpperCase());

        String token = field(login(email, PASSWORD), "accessToken");

        RSAKey published = (RSAKey) JWKSet.parse(send(get("/.well-known/jwks.json")).getContentAsString())
                .getKeyByKeyId(SignedJWT.parse(token).getHeader().getKeyID());
        Jwt jwt = NimbusJwtDecoder.withPublicKey(published.toRSAPublicKey()).build().decode(token);
        assertThat(jwt.getSubject()).isEqualTo(userId);
        assertThat(jwt.getClaims()).containsOnlyKeys("iss", "aud", "sub", "roles", "iat", "exp", "jti");
        assertThat(jwt.getClaims().toString()).doesNotContainIgnoringCase(email).doesNotContain("Nimal", PASSWORD);
        assertThat(ownDecoder.decode(token).getSubject()).isEqualTo(userId);

        String hash = jdbc.queryForObject("select password_hash from app_user where email = ?", String.class, email);
        assertThat(hash).startsWith("$2a$12$");
    }

    @Test
    void ownDecoderAppliesTheSharedValidators() throws Exception {
        String serviceToken = field(serviceToken("loan-service", TestKeys.LOAN_SECRET), "accessToken");

        // Accepted by the decoder, but refused on the public API.
        assertThat(ownDecoder.decode(serviceToken).getSubject()).isEqualTo("svc:loan-service");
        var response = send(get("/api/v1/auth/anything").header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceToken));
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(field(response, "errorCode")).isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void rejectsTheSameEmailInAnotherCase() throws Exception {
        String email = newEmail();
        register(email);

        var response = send(registration(email.toUpperCase()));

        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(field(response, "errorCode")).isEqualTo("CONFLICT");
    }

    @Test
    void locksAfterFiveFailuresAndLooksLikeAWrongPassword() throws Exception {
        String email = newEmail();
        register(email);
        String wrong = null;
        for (int i = 0; i < 5; i++) {
            wrong = comparable(login(email, "Wrong-password-1"));
        }

        var locked = login(email, PASSWORD);

        assertThat(locked.getStatus()).isEqualTo(401);
        assertThat(comparable(locked)).isEqualTo(wrong)
                .isEqualTo(comparable(login(newEmail(), PASSWORD)));

        jdbc.update("update app_user set locked_until = now() - interval '1 second' where email = ?", email);
        assertThat(login(email, PASSWORD).getStatus()).isEqualTo(200);
        assertThat(failures(email)).isZero();
    }

    @Test
    void successResetsTheFailureCount() throws Exception {
        String email = newEmail();
        register(email);
        for (int i = 0; i < 4; i++) {
            login(email, "Wrong-password-1");
        }

        assertThat(login(email, PASSWORD).getStatus()).isEqualTo(200);
        assertThat(failures(email)).isZero();
    }

    @Test
    void parallelGuessesCannotExceedTheLimit() throws Exception {
        String email = newEmail();
        register(email);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                results.add(executor.submit(() -> login(email, "Wrong-password-1").getStatus()));
            }
            for (Future<Integer> result : results) {
                assertThat(result.get()).isEqualTo(401);
            }
        }

        assertThat(failures(email)).isEqualTo(5);
    }

    @Test
    void issuesServiceTokensWithTheRegisteredScopes() throws Exception {
        Jwt loan = ownDecoder.decode(field(serviceToken("loan-service", TestKeys.LOAN_SECRET), "accessToken"));
        Jwt payment = ownDecoder.decode(
                field(serviceToken("payment-service", TestKeys.PAYMENT_SECRET), "accessToken"));

        assertThat(loan.getClaimAsStringList("scope"))
                .containsExactly("payments:disburse", "notifications:send");
        assertThat(payment.getSubject()).isEqualTo("svc:payment-service");
        assertThat(payment.getClaimAsStringList("scope")).containsExactly("notifications:send");
        assertThat(serviceToken("loan-service", "wrong-secret-wrong").getStatus()).isEqualTo(401);
    }

    @Test
    void publicEndpointsIgnoreAnExpiredToken() throws Exception {
        String email = newEmail();
        register(email);
        String expired = "Bearer " + expiredToken();

        var login = send(json("/api/v1/auth/login",
                "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD))
                .header(HttpHeaders.AUTHORIZATION, expired));

        assertThat(login.getStatus()).isEqualTo(200);
        assertThat(send(get("/.well-known/jwks.json").header(HttpHeaders.AUTHORIZATION, expired)).getStatus())
                .isEqualTo(200);
        // The same token is refused everywhere else.
        assertThat(send(get("/api/v1/auth/anything").header(HttpHeaders.AUTHORIZATION, expired)).getStatus())
                .isEqualTo(401);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Bearer garbage", "Bearer !!! not a token", "Basic !!!"})
    void registerIgnoresAnUnusableAuthorizationHeader(String header) throws Exception {
        var response = send(registration(newEmail()).header(HttpHeaders.AUTHORIZATION, header));

        assertThat(response.getStatus()).isEqualTo(201);
    }

    @Test
    void reportsHealthWithoutAuthentication() throws Exception {
        assertThat(send(get("/actuator/health")).getStatus()).isEqualTo(200);
    }

    private static String expiredToken() throws JOSEException {
        Instant past = Instant.now().minusSeconds(3600);
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), new JWTClaimsSet.Builder()
                .issuer("apexbank-identity")
                .audience("apexbank-api")
                .subject(UUID.randomUUID().toString())
                .issueTime(Date.from(past.minusSeconds(900)))
                .expirationTime(Date.from(past))
                .build());
        jwt.sign(new RSASSASigner(TestKeys.KEYS.getPrivate()));
        return jwt.serialize();
    }

    private static String newEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }

    private int failures(String email) {
        return jdbc.queryForObject("select failed_login_count from app_user where email = ?", Integer.class, email);
    }

    private MockHttpServletRequestBuilder registration(String email) {
        return json("/api/v1/auth/register",
                "{\"email\":\"%s\",\"password\":\"%s\",\"fullName\":\"Nimal Perera\"}".formatted(email, PASSWORD));
    }

    private String register(String email) throws Exception {
        var response = send(registration(email));
        assertThat(response.getStatus()).isEqualTo(201);
        return field(response, "userId");
    }

    private MockHttpServletResponse login(String email, String password) throws Exception {
        return send(json("/api/v1/auth/login",
                "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }

    private MockHttpServletResponse serviceToken(String client, String secret) throws Exception {
        return send(post("/internal/v1/service-tokens").with(httpBasic(client, secret)));
    }

    private static MockHttpServletRequestBuilder json(String path, String body) {
        return post(path).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }

    private static String field(MockHttpServletResponse response, String name) throws Exception {
        return JSON.readTree(response.getContentAsString()).get(name).asString();
    }

    /** The problem body without the per-request correlation ID. */
    private static String comparable(MockHttpServletResponse response) throws Exception {
        return response.getStatus() + response.getContentAsString().replaceAll("\"correlationId\":\"[^\"]*\"", "");
    }
}
