package lk.apexbank.loan.support;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;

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
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;

/** Real RS256 tokens from a key generated at test runtime, with its JWKS served over HTTP. */
public final class Tokens {

    private static final RSAKey KEY = key();
    /** What loan-service is given when it asks for its own token. */
    public static final String SERVICE_TOKEN = service("loan-service", "payments:disburse", "notifications:send");
    private static final WireMockServer IDENTITY = identity();

    private Tokens() {
    }

    /** Stands in for identity-service: the JWKS and the token endpoint. */
    public static String identityUrl() {
        return IDENTITY.baseUrl();
    }

    public static String jwksUri() {
        return IDENTITY.baseUrl() + "/.well-known/jwks.json";
    }

    public static String user(String subject) {
        return token(subject, claims -> claims.claim("roles", List.of("CUSTOMER")));
    }

    public static String service(String name, String... scopes) {
        return token("svc:" + name, claims -> claims.claim("scope", List.of(scopes)));
    }

    public static String token(String subject, Consumer<JWTClaimsSet.Builder> customizer) {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer("apexbank-identity")
                .audience("apexbank-api")
                .subject(subject)
                .expirationTime(Date.from(Instant.now().plusSeconds(300)));
        customizer.accept(claims);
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
        server.stubFor(com.github.tomakehurst.wiremock.client.WireMock
                .post(urlPathEqualTo("/internal/v1/service-tokens"))
                .willReturn(okJson("{\"accessToken\":\"" + SERVICE_TOKEN
                        + "\",\"tokenType\":\"Bearer\",\"expiresIn\":300}")));
        return server;
    }
}
