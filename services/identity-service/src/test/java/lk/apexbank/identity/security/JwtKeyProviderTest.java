package lk.apexbank.identity.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.KeyPair;
import java.time.Duration;
import lk.apexbank.identity.config.JwtProperties;
import lk.apexbank.identity.support.TestKeys;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;

class JwtKeyProviderTest {

    private static final String PRIVATE = TestKeys.privatePem(TestKeys.KEYS);
    private static final String PUBLIC = TestKeys.publicPem(TestKeys.KEYS);

    @Test
    void loadsFromFilesAndPublishesOnlyThePublicKey() {
        JwtKeyProvider keys = provider(null, file(PRIVATE), null, file(PUBLIC), "kid");

        assertThat(keys.publicJwk().isPrivate()).isFalse();
        assertThat(keys.keyId()).isEqualTo("kid");
    }

    @Test
    void prefersThePemStringOverTheLocation() {
        KeyPair other = TestKeys.generate(2048);

        JwtKeyProvider keys = provider(PRIVATE, file(TestKeys.privatePem(other)), PUBLIC,
                file(TestKeys.publicPem(other)), "kid");

        assertThat(keys.publicKey()).isEqualTo(TestKeys.KEYS.getPublic());
    }

    @Test
    void failsFastWithAClearMessage() {
        assertThatThrownBy(() -> provider(null, null, PUBLIC, null, "kid"))
                .hasMessageContaining("Missing JWT private key");
        assertThatThrownBy(() -> provider(null, new FileSystemResource("/does/not/exist"), PUBLIC, null, "kid"))
                .hasMessageContaining("Cannot read the JWT private key");
        assertThatThrownBy(() -> provider(PRIVATE, null, null, null, "kid"))
                .hasMessageContaining("Missing JWT public key");
        assertThatThrownBy(() -> provider(PRIVATE, null, PUBLIC, null, " "))
                .hasMessageContaining("key-id");
        assertThatThrownBy(() -> provider(PRIVATE, null, PUBLIC, null, "${JWT_KEY_ID}"))
                .hasMessageContaining("key-id");
    }

    @Test
    void refusesMalformedMismatchedOrShortKeys() {
        assertThatThrownBy(() -> provider(PUBLIC, null, PUBLIC, null, "kid")).hasMessageContaining("PKCS#8");
        assertThatThrownBy(() -> provider(PRIVATE, null, PRIVATE, null, "kid")).hasMessageContaining("X.509");
        assertThatThrownBy(() -> provider(PRIVATE, null, TestKeys.publicPem(TestKeys.generate(2048)), null, "kid"))
                .hasMessageContaining("do not belong together");
        KeyPair small = TestKeys.generate(1024);
        assertThatThrownBy(() -> provider(TestKeys.privatePem(small), null, TestKeys.publicPem(small), null, "kid"))
                .hasMessageContaining("at least 2048");
    }

    private static Resource file(String pem) {
        return new ByteArrayResource(pem.getBytes());
    }

    private static JwtKeyProvider provider(String privateKey, Resource privateLocation, String publicKey,
            Resource publicLocation, String keyId) {
        return new JwtKeyProvider(new JwtProperties(privateKey, privateLocation, publicKey, publicLocation, keyId,
                Duration.ofMinutes(15)));
    }
}
