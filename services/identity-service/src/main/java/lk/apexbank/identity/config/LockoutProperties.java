package lk.apexbank.identity.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("apexbank.identity.lockout")
public record LockoutProperties(
        @DefaultValue("5") @Min(1) int maxAttempts,
        @DefaultValue("15m") @NotNull Duration duration) {
}
