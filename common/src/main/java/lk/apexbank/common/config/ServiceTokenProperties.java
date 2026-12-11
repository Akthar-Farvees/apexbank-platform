package lk.apexbank.common.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** Client credentials of a service that calls others in the background. The secret has no default. */
@Validated
@ConfigurationProperties("apexbank.service-token")
public record ServiceTokenProperties(
        @NotBlank String clientId,
        @NotBlank String clientSecret,
        @DefaultValue("http://localhost:8081") @NotBlank String identityBaseUrl,
        @DefaultValue("30s") @NotNull Duration refreshMargin) {

    @Override
    public String toString() {
        return "ServiceTokenProperties[clientId=" + clientId + ", identityBaseUrl=" + identityBaseUrl + "]";
    }
}
