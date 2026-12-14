package lk.apexbank.gateway.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

/**
 * @param trustedProxies CIDR blocks whose {@code X-Forwarded-For} header is believed; empty by default
 * @param allowedOrigins CORS origins; empty means no cross-origin access
 */
@Validated
@ConfigurationProperties("apexbank.gateway")
public record GatewayProperties(
        @NotBlank String jwksUri,
        @DefaultValue("apexbank-identity") @NotBlank String issuer,
        @DefaultValue("apexbank-api") @NotBlank String audience,
        @DefaultValue List<String> trustedProxies,
        @DefaultValue List<String> allowedOrigins,
        @DefaultValue("1MB") @NotNull DataSize maxRequestSize,
        @DefaultValue @Valid RateLimits rateLimit) {

    public record RateLimits(@DefaultValue @Valid User user, @DefaultValue @Valid PerIp login,
            @DefaultValue @Valid PerIp register) {
    }

    /** Per JWT {@code sub}: a sustained rate with a burst. */
    public record User(@DefaultValue("40") @Min(1) int capacity, @DefaultValue("20") @Min(1) int perSecond) {
    }

    /** Per client IP: a fixed number of requests per minute. */
    public record PerIp(@DefaultValue("5") @Min(1) int perMinute) {
    }
}
