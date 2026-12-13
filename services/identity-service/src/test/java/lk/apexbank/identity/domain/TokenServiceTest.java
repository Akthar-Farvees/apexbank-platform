package lk.apexbank.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import lk.apexbank.common.config.ApexBankSecurityProperties;
import lk.apexbank.identity.config.JwtProperties;
import lk.apexbank.identity.security.JwtKeyProvider;
import lk.apexbank.identity.support.TestKeys;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

class TokenServiceTest {

    private final Instant now = Instant.now();
    private final JwtKeyProvider keys = new JwtKeyProvider(new JwtProperties(TestKeys.privatePem(TestKeys.KEYS),
            null, TestKeys.publicPem(TestKeys.KEYS), null, "kid-1", Duration.ofMinutes(15)));
    private final TokenService service = new TokenService(
            new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(keys.signingKey()))), keys,
            new ApexBankSecurityProperties("apexbank-identity", "apexbank-api"), Clock.fixed(now, ZoneOffset.UTC));

    @Test
    void userTokenHasExactlyTheDocumentedClaims() {
        UUID userId = UUID.randomUUID();

        IssuedToken token = service.userToken(userId, List.of("CUSTOMER"));
        Jwt jwt = decode(token);

        assertThat(jwt.getHeaders()).containsEntry("alg", "RS256").containsEntry("kid", "kid-1");
        assertThat(jwt.getClaims()).containsOnlyKeys("iss", "aud", "sub", "roles", "iat", "exp", "jti");
        assertThat(jwt.getSubject()).isEqualTo(userId.toString());
        assertThat(jwt.getClaimAsString("iss")).isEqualTo("apexbank-identity");
        assertThat(jwt.getAudience()).containsExactly("apexbank-api");
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("CUSTOMER");
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(15));
        assertThat(token.expiresInSeconds()).isEqualTo(900);
        assertThat(token.toString()).doesNotContain(token.value());
    }

    @Test
    void serviceTokenHasPrefixedSubjectScopesAndFiveMinutes() {
        IssuedToken token = service.serviceToken("loan-service", List.of("payments:disburse"));
        Jwt jwt = decode(token);

        assertThat(jwt.getSubject()).isEqualTo("svc:loan-service");
        assertThat(jwt.getClaimAsStringList("scope")).containsExactly("payments:disburse");
        assertThat(jwt.getClaims()).doesNotContainKey("roles");
        assertThat(token.expiresInSeconds()).isEqualTo(300);
    }

    private Jwt decode(IssuedToken token) {
        return NimbusJwtDecoder.withPublicKey(keys.publicKey()).build().decode(token.value());
    }
}
