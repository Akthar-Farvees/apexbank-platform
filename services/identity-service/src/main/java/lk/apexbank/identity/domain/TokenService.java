package lk.apexbank.identity.domain;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import lk.apexbank.common.config.ApexBankSecurityProperties;
import lk.apexbank.common.security.Subjects;
import lk.apexbank.identity.security.JwtKeyProvider;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/** Signs user and service tokens (RS256). Tokens carry no personal data. */
@Service
public class TokenService {

    static final Duration SERVICE_TOKEN_TTL = Duration.ofMinutes(5);

    private final JwtEncoder encoder;
    private final JwtKeyProvider keys;
    private final ApexBankSecurityProperties expected;
    private final Clock clock;

    public TokenService(JwtEncoder encoder, JwtKeyProvider keys, ApexBankSecurityProperties expected,
            Clock clock) {
        this.encoder = encoder;
        this.keys = keys;
        this.expected = expected;
        this.clock = clock;
    }

    public IssuedToken userToken(UUID userId, List<String> roles) {
        return sign(userId.toString(), "roles", roles, keys.ttl());
    }

    public IssuedToken serviceToken(String clientId, List<String> scopes) {
        return sign(Subjects.SERVICE_PREFIX + clientId, "scope", scopes, SERVICE_TOKEN_TTL);
    }

    private IssuedToken sign(String subject, String claim, List<String> values, Duration ttl) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(expected.issuer())
                .audience(List.of(expected.audience()))
                .subject(subject)
                .claim(claim, values)
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .id(UUID.randomUUID().toString())
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).keyId(keys.keyId()).build();
        String value = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedToken(value, ttl.toSeconds());
    }
}
