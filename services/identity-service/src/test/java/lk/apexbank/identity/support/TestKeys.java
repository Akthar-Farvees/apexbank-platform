package lk.apexbank.identity.support;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.UUID;
import org.springframework.test.context.DynamicPropertyRegistry;

/** Keys and client secrets generated at test runtime; nothing is committed. */
public final class TestKeys {

    public static final KeyPair KEYS = generate(2048);
    public static final String LOAN_SECRET = UUID.randomUUID().toString();
    public static final String PAYMENT_SECRET = UUID.randomUUID().toString();
    public static final String KEY_ID = "test-key";

    private TestKeys() {
    }

    public static void register(DynamicPropertyRegistry registry) {
        registry.add("apexbank.jwt.private-key", () -> privatePem(KEYS));
        registry.add("apexbank.jwt.public-key", () -> publicPem(KEYS));
        registry.add("apexbank.jwt.key-id", () -> KEY_ID);
        registry.add("apexbank.identity.service-clients.loan-service.secret", () -> LOAN_SECRET);
        registry.add("apexbank.identity.service-clients.payment-service.secret", () -> PAYMENT_SECRET);
        registry.add("spring.datasource.password", () -> "unused-without-a-database");
    }

    public static KeyPair generate(int bits) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(bits);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public static String privatePem(KeyPair keys) {
        return pem("PRIVATE KEY", keys.getPrivate().getEncoded());
    }

    public static String publicPem(KeyPair keys) {
        return pem("PUBLIC KEY", keys.getPublic().getEncoded());
    }

    private static String pem(String label, byte[] der) {
        return "-----BEGIN " + label + "-----\n"
                + Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(der)
                + "\n-----END " + label + "-----\n";
    }
}
