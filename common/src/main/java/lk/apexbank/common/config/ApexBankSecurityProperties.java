package lk.apexbank.common.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** Expected issuer and audience of every accepted JWT. */
@Validated
@ConfigurationProperties("apexbank.security.jwt")
public record ApexBankSecurityProperties(
        @DefaultValue("apexbank-identity") @NotBlank String issuer,
        @DefaultValue("apexbank-api") @NotBlank String audience) {
}
