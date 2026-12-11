package lk.apexbank.common.testapp;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;

/** Signs RS256 tokens with a key pair generated at test runtime; nothing is committed. */
public final class TestJwts {

    private static final KeyPair KEYS = generate();

    private TestJwts() {
    }

    public static String publicKeyLocation() {
        try {
            Path file = Files.createTempFile("jwt-public", ".pem");
            file.toFile().deleteOnExit();
            Base64.Encoder encoder = Base64.getMimeEncoder(64, new byte[] {'\n'});
            Files.writeString(file, "-----BEGIN PUBLIC KEY-----\n"
                    + encoder.encodeToString(KEYS.getPublic().getEncoded())
                    + "\n-----END PUBLIC KEY-----\n");
            return file.toUri().toString();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    public static String token(String subject) {
        return token(subject, claims -> { });
    }

    public static String token(String subject, Consumer<JWTClaimsSet.Builder> customizer) {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer("apexbank-identity")
                .audience("apexbank-api")
                .subject(subject)
                .issueTime(Date.from(Instant.now()))
                .expirationTime(Date.from(Instant.now().plusSeconds(300)));
        if (subject.startsWith("svc:")) {
            claims.claim("scope", List.of("notifications:send"));
        } else {
            claims.claim("roles", List.of("CUSTOMER"));
        }
        customizer.accept(claims);
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims.build());
        try {
            jwt.sign(new RSASSASigner(KEYS.getPrivate()));
        } catch (JOSEException ex) {
            throw new IllegalStateException(ex);
        }
        return jwt.serialize();
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
