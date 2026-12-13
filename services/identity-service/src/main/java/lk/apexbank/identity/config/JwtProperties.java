package lk.apexbank.identity.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

/**
 * Signing keys. Each key is a PEM string (preferred, used from Phase 3) or a file location.
 * Validation is done by {@code JwtKeyProvider}, which can give a precise message.
 */
@ConfigurationProperties("apexbank.jwt")
public record JwtProperties(
        String privateKey,
        Resource privateKeyLocation,
        String publicKey,
        Resource publicKeyLocation,
        String keyId,
        @DefaultValue("15m") Duration ttl) {

    @Override
    public String toString() {
        return "JwtProperties[keyId=" + keyId + ", ttl=" + ttl + "]";
    }
}
