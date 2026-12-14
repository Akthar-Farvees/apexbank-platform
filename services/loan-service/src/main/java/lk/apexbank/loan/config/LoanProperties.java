package lk.apexbank.loan.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** The lending rules and the tuning of the calls around them. */
@Validated
@ConfigurationProperties("apexbank.loan")
public record LoanProperties(
        @DefaultValue("5000.00") @NotNull @DecimalMin("0.01") BigDecimal minAmount,
        @DefaultValue("100000.00") @NotNull @DecimalMin("0.01") BigDecimal maxAmount,
        @DefaultValue("0.015") @NotNull @DecimalMin("0") BigDecimal monthlyInterestRate,
        @DefaultValue("1") @Min(1) int minTermMonths,
        @DefaultValue("24") @Min(1) int maxTermMonths,
        @DefaultValue @Valid Disbursement disbursement,
        @DefaultValue @Valid Calls calls,
        @DefaultValue @Valid Notifications notifications) {

    public record Disbursement(
            @DefaultValue("30s") @NotNull Duration retryInterval,
            @DefaultValue("60s") @NotNull Duration approvedStaleAfter,
            @DefaultValue("25s") @NotNull Duration runTimeBudget) {
    }

    /** Synchronous calls: timeouts, retry and circuit breaker. */
    public record Calls(
            @DefaultValue("2s") @NotNull Duration connectTimeout,
            @DefaultValue("3s") @NotNull Duration readTimeout,
            @DefaultValue("3") @Min(1) int maxAttempts,
            @DefaultValue("200ms") @NotNull Duration initialBackoff,
            @DefaultValue("1s") @NotNull Duration retryWithin,
            @DefaultValue("20") @Min(1) int circuitWindow,
            @DefaultValue("10") @Min(1) int circuitMinimumCalls,
            @DefaultValue("50") @Min(1) float circuitFailureRate,
            @DefaultValue("10s") @NotNull Duration circuitOpenFor) {
    }

    /** How many notifications are sent at once, how many may wait, and how long each call may take. */
    public record Notifications(
            @DefaultValue("20") @Min(1) int concurrency,
            @DefaultValue("500") @Min(1) int queueCapacity,
            @DefaultValue("2s") @NotNull Duration timeout) {
    }
}
