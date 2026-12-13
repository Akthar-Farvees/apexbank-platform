package lk.apexbank.identity.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.util.Base64;
import lk.apexbank.identity.config.JwtProperties;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/** Loads the RSA key pair once at startup, and stops the application if it is missing or unusable. */
@Component
public class JwtKeyProvider {

    private static final int MIN_MODULUS_BITS = 2048;

    private final RSAKey signingKey;
    private final Duration ttl;

    public JwtKeyProvider(JwtProperties properties) {
        String keyId = properties.keyId();
        if (keyId == null || keyId.isBlank() || keyId.startsWith("${")) {
            throw new IllegalStateException("apexbank.jwt.key-id (JWT_KEY_ID) must be set");
        }
        RSAPrivateKey privateKey = privateKey(pem("private", properties.privateKey(), properties.privateKeyLocation()));
        RSAPublicKey publicKey = publicKey(pem("public", properties.publicKey(), properties.publicKeyLocation()));
        if (!publicKey.getModulus().equals(privateKey.getModulus())) {
            throw new IllegalStateException("apexbank.jwt private and public keys do not belong together");
        }
        if (publicKey.getModulus().bitLength() < MIN_MODULUS_BITS) {
            throw new IllegalStateException("apexbank.jwt keys must be at least " + MIN_MODULUS_BITS + " bits");
        }
        this.signingKey = new RSAKey.Builder(publicKey)
                .privateKey(privateKey)
                .keyID(keyId)
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.RS256)
                .build();
        this.ttl = properties.ttl();
    }

    /** Contains the private key: only for the encoder. */
    public RSAKey signingKey() {
        return signingKey;
    }

    public RSAKey publicJwk() {
        return signingKey.toPublicJWK();
    }

    public RSAPublicKey publicKey() {
        try {
            return signingKey.toRSAPublicKey();
        } catch (com.nimbusds.jose.JOSEException ex) {
            throw new IllegalStateException("Cannot read the public key", ex);
        }
    }

    public String keyId() {
        return signingKey.getKeyID();
    }

    public Duration ttl() {
        return ttl;
    }

    private static String pem(String kind, String value, Resource location) {
        if (value != null && !value.isBlank()) {
            return value;
        }
        String property = "apexbank.jwt." + kind + "-key";
        if (location == null) {
            throw new IllegalStateException("Missing JWT " + kind + " key: set " + property + " or " + property
                    + "-location");
        }
        try (InputStream input = location.getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.US_ASCII);
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot read the JWT " + kind + " key from " + location.getDescription()
                    + " (does the file exist and is it readable by this user?)", ex);
        }
    }

    private static RSAPrivateKey privateKey(String pem) {
        try {
            return (RSAPrivateKey) KeyFactory.getInstance("RSA")
                    .generatePrivate(new PKCS8EncodedKeySpec(decode(pem, "PRIVATE KEY")));
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            // The cause is dropped so that no key material can reach the log.
            throw new IllegalStateException("The JWT private key is not a PKCS#8 RSA PEM");
        }
    }

    private static RSAPublicKey publicKey(String pem) {
        try {
            return (RSAPublicKey) KeyFactory.getInstance("RSA")
                    .generatePublic(new X509EncodedKeySpec(decode(pem, "PUBLIC KEY")));
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalStateException("The JWT public key is not an X.509 RSA PEM");
        }
    }

    private static byte[] decode(String pem, String label) {
        String begin = "-----BEGIN " + label + "-----";
        String end = "-----END " + label + "-----";
        String text = pem.strip();
        if (!text.startsWith(begin) || !text.endsWith(end)) {
            throw new IllegalArgumentException("Unexpected PEM type");
        }
        return Base64.getMimeDecoder().decode(text.substring(begin.length(), text.length() - end.length()));
    }
}
