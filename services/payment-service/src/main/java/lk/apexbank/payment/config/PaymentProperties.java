package lk.apexbank.payment.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** Business limits and tuning. */
@Validated
@ConfigurationProperties("apexbank.payment")
public record PaymentProperties(
        @DefaultValue @Valid Transfer transfer,
        @DefaultValue("2s") @NotNull Duration lockTimeout,
        @DefaultValue @Valid Notifications notifications) {

    public record Transfer(
            @DefaultValue("0.01") @NotNull @DecimalMin("0.01") BigDecimal minAmount,
            @DefaultValue("200000.00") @NotNull @DecimalMin("0.01") BigDecimal maxAmount) {
    }

    /** How many notifications are sent at once, how many may wait, and how long each call may take. */
    public record Notifications(
            @DefaultValue("20") @Min(1) int concurrency,
            @DefaultValue("500") @Min(1) int queueCapacity,
            @DefaultValue("2s") @NotNull Duration timeout) {
    }
}
