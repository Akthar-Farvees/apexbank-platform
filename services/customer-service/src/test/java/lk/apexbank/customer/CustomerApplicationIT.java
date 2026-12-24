package lk.apexbank.customer;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.sql.Connection;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

/**
 * DEBUG logging is on. neverLogsAFullNicOrPhone checks the application's own log lines (lk.apexbank loggers), not
 * framework logs.
 */
@SpringBootTest(properties = {"logging.level.lk.apexbank=DEBUG", "logging.level.org.springframework.web=DEBUG",
        "logging.level.org.hibernate.SQL=DEBUG"})
@AutoConfigureMockMvc
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class CustomerApplicationIT {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final RSAKey KEY = key();
    private static final WireMockServer IDENTITY = identity();

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16.16-alpine3.24");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("CUSTOMER_DB_PASSWORD", postgres::getPassword);
        registry.add("IDENTITY_JWKS_URI", () -> IDENTITY.baseUrl() + "/.well-known/jwks.json");
    }

    @ParameterizedTest
    @ValueSource(strings = {"912345678V", "871234567x", "199123456789"})
    void savesAProfileAndVerifiesAMatchingNic(String nic) throws Exception {
        String me = UUID.randomUUID().toString();

        assertThat(send(save(nic), me).getStatus()).isEqualTo(200);
        assertThat(field(send(MockMvcRequestBuilders.get("/api/v1/customers/me"), me), "kycStatus"))
                .isEqualTo("NOT_SUBMITTED");
        assertThat(field(send(kyc("NIC", nic), me), "kycStatus")).isEqualTo("VERIFIED");

        var summary = send(MockMvcRequestBuilders.get("/internal/v1/customers/" + me), me);
        assertThat(field(summary, "kycStatus")).isEqualTo("VERIFIED");
        assertThat(summary.getContentAsString()).doesNotContain(nic, "+9477");
    }

    @Test
    void rejectsAMismatchThenAcceptsTheRightNumber() throws Exception {
        String me = UUID.randomUUID().toString();
        send(save("923456789V"), me);

        assertThat(field(send(kyc("NIC", "923456780V"), me), "kycStatus")).isEqualTo("REJECTED");
        assertThat(status(me)).isEqualTo("REJECTED");
        assertThat(field(send(kyc("NIC", "923456789V"), me), "kycStatus")).isEqualTo("VERIFIED");

        send(save("198812345678"), me);
        assertThat(status(me)).isEqualTo("NOT_SUBMITTED");
    }

    @Test
    void verifiesANicForOneCustomerOnly() throws Exception {
        String first = UUID.randomUUID().toString();
        String second = UUID.randomUUID().toString();
        send(save("934567890V"), first);
        send(save("934567890v"), second);
        assertThat(field(send(kyc("NIC", "934567890V"), first), "kycStatus")).isEqualTo("VERIFIED");

        var refused = send(kyc("NIC", "934567890v"), second);

        // Indistinguishable from any other failed check.
        assertThat(refused.getStatus()).isEqualTo(200);
        assertThat(refused.getContentAsString())
                .isEqualTo("{\"customerId\":\"%s\",\"kycStatus\":\"REJECTED\"}".formatted(second));
        assertThat(status(second)).isEqualTo("REJECTED");
        // The holder can submit again; once they give the NIC up, someone else can verify it.
        assertThat(field(send(kyc("NIC", "934567890V"), first), "kycStatus")).isEqualTo("VERIFIED");
        send(save("198765432109"), first);
        assertThat(field(send(kyc("NIC", "934567890v"), second), "kycStatus")).isEqualTo("VERIFIED");
    }

    @Test
    void concurrentSubmissionsOfOneNicVerifyExactlyOne() throws Exception {
        for (int round = 0; round < 10; round++) {
            String nic = "1970000000" + (10 + round);
            List<String> ids = List.of(UUID.randomUUID().toString(), UUID.randomUUID().toString());
            for (String id : ids) {
                send(save(nic), id);
            }
            var start = new CountDownLatch(1);
            try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                List<Future<String>> results = new ArrayList<>();
                for (String id : ids) {
                    results.add(executor.submit(() -> {
                        start.await();
                        return field(send(kyc("NIC", nic), id), "kycStatus");
                    }));
                }
                start.countDown();
                assertThat(List.of(results.get(0).get(), results.get(1).get()))
                        .containsExactlyInAnyOrder("VERIFIED", "REJECTED");
            }
        }
    }

    /** Forces the race: the rival's row is written but not committed when the check runs. */
    @Test
    void reportsAUniqueViolationAsRejected(CapturedOutput output) throws Exception {
        String me = UUID.randomUUID().toString();
        String nic = "196912345678";
        send(save(nic), me);

        try (Connection rival = dataSource.getConnection();
                var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            rival.setAutoCommit(false);
            try (var insert = rival.prepareStatement("insert into customer values "
                    + "(gen_random_uuid(), 'Rival', '+94771111111', ?, 'a', 'VERIFIED', now(), now())")) {
                insert.setString(1, nic);
                insert.executeUpdate();
            }
            Future<MockHttpServletResponse> response = executor.submit(() -> send(kyc("NIC", nic), me));
            awaitBlockedTransaction();
            rival.commit();

            assertThat(response.get().getStatus()).isEqualTo(200);
            assertThat(field(response.get(), "kycStatus")).isEqualTo("REJECTED");
        }
        assertThat(status(me)).isEqualTo("REJECTED");
        assertThat(output.getAll()).contains("uq_customer_verified_nic").doesNotContain(nic);
    }

    @Test
    void needsAProfileBeforeKycOrReading() throws Exception {
        String me = UUID.randomUUID().toString();

        for (var request : new MockHttpServletRequestBuilder[] {kyc("NIC", "912345678V"),
                MockMvcRequestBuilders.get("/api/v1/customers/me"),
                MockMvcRequestBuilders.get("/internal/v1/customers/" + me)}) {
            var response = send(request, me);
            assertThat(response.getStatus()).isEqualTo(404);
            assertThat(field(response, "errorCode")).isEqualTo("NOT_FOUND");
        }
    }

    @Test
    void keepsCustomersApart() throws Exception {
        String owner = UUID.randomUUID().toString();
        String other = UUID.randomUUID().toString();
        send(save("912345678V"), owner);
        send(save("199123456789"), other);

        var response = send(MockMvcRequestBuilders.get("/internal/v1/customers/" + owner), other);

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString()).doesNotContain("Nimal");
        assertThat(field(send(MockMvcRequestBuilders.get("/api/v1/customers/me"), other), "nic"))
                .isEqualTo("199123456789");
        assertThat(send(MockMvcRequestBuilders.get("/internal/v1/customers/" + owner), "svc:loan-service")
                .getStatus()).isEqualTo(403);
    }

    @Test
    void parallelFirstSavesAllSucceed() throws Exception {
        String me = UUID.randomUUID().toString();

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                results.add(executor.submit(() -> send(save("912345678V"), me).getStatus()));
            }
            for (Future<Integer> result : results) {
                assertThat(result.get()).isEqualTo(200);
            }
        }

        assertThat(jdbc.queryForObject("select count(*) from customer where customer_id = ?::uuid",
                Integer.class, me)).isOne();
    }

    @ParameterizedTest
    @ValueSource(strings = {"audience", "issuer", "expired"})
    void refusesInvalidTokens(String fault) throws Exception {
        JWTClaimsSet.Builder claims = claims(UUID.randomUUID().toString());
        switch (fault) {
            case "audience" -> claims.audience("another-api");
            case "issuer" -> claims.issuer("someone-else");
            default -> claims.expirationTime(Date.from(Instant.now().minusSeconds(600)));
        }

        var response = mvc.perform(MockMvcRequestBuilders.get("/api/v1/customers/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sign(claims))).andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(field(response, "errorCode")).isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void neverLogsAFullNicOrPhone(CapturedOutput output) throws Exception {
        String me = UUID.randomUUID().toString();
        String nic = "200012345678";
        String phone = "+94719876543";

        send(json(MockMvcRequestBuilders.put("/api/v1/customers/me"), profile(nic, phone)), me);
        send(kyc("NIC", nic), me);
        send(MockMvcRequestBuilders.get("/api/v1/customers/me"), me);
        // Refused requests must not echo the values either.
        send(json(MockMvcRequestBuilders.put("/api/v1/customers/me"), profile(nic, "0719876543")), me);
        send(json(MockMvcRequestBuilders.put("/api/v1/customers/me"), "{\"nic\":\"" + nic + "\",\"x\":1}"), me);

        // Only the application's own ECS lines: library DEBUG lines carry random digits.
        String applicationLog = output.getAll().lines()
                .filter(line -> line.startsWith("{") && JSON.readTree(line).path("log").path("logger")
                        .asString("").startsWith("lk.apexbank"))
                .collect(Collectors.joining("\n"));
        assertThat(applicationLog)
                .contains("Profile saved", "********5678", "+9471****543")
                .doesNotContain(nic, phone, "0719876543", "719876");
    }

    @Test
    void reportsHealthWithoutAuthentication() throws Exception {
        assertThat(mvc.perform(MockMvcRequestBuilders.get("/actuator/health")).andReturn().getResponse()
                .getStatus()).isEqualTo(200);
    }

    private void awaitBlockedTransaction() throws InterruptedException {
        Instant deadline = Instant.now().plusSeconds(10);
        while (jdbc.queryForObject("select count(*) from pg_stat_activity where wait_event_type = 'Lock'",
                Integer.class) == 0) {
            assertThat(Instant.now()).isBefore(deadline);
            Thread.sleep(20);
        }
    }

    private String status(String customerId) {
        return jdbc.queryForObject("select kyc_status from customer where customer_id = ?::uuid", String.class,
                customerId);
    }

    private static String profile(String nic, String phone) {
        return """
                {"fullName":"Nimal Perera","phone":"%s","nic":"%s","address":"12 Temple Road"}""".formatted(phone, nic);
    }

    private static MockHttpServletRequestBuilder save(String nic) {
        return json(MockMvcRequestBuilders.put("/api/v1/customers/me"), profile(nic, "+94771234567"));
    }

    private static MockHttpServletRequestBuilder kyc(String type, String number) {
        return json(MockMvcRequestBuilders.post("/api/v1/customers/me/kyc"),
                "{\"documentType\":\"%s\",\"documentNumber\":\"%s\"}".formatted(type, number));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request, String subject) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + sign(claims(subject))))
                .andReturn().getResponse();
    }

    private static String field(MockHttpServletResponse response, String name) throws Exception {
        return JSON.readTree(response.getContentAsString()).get(name).asString();
    }

    private static JWTClaimsSet.Builder claims(String subject) {
        return new JWTClaimsSet.Builder()
                .issuer("apexbank-identity")
                .audience("apexbank-api")
                .subject(subject)
                .expirationTime(Date.from(Instant.now().plusSeconds(300)));
    }

    private static String sign(JWTClaimsSet.Builder claims) {
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY.getKeyID()).build(),
                claims.build());
        try {
            jwt.sign(new RSASSASigner(KEY));
        } catch (JOSEException ex) {
            throw new IllegalStateException(ex);
        }
        return jwt.serialize();
    }

    private static RSAKey key() {
        try {
            return new RSAKeyGenerator(2048).keyID("test-key").keyUse(KeyUse.SIGNATURE).generate();
        } catch (JOSEException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static WireMockServer identity() {
        WireMockServer server = new WireMockServer(options().dynamicPort());
        server.start();
        server.stubFor(get(urlPathEqualTo("/.well-known/jwks.json"))
                .willReturn(okJson(new JWKSet(KEY.toPublicJWK()).toString())));
        return server;
    }
}
