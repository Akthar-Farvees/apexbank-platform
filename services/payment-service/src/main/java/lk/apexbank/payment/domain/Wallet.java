package lk.apexbank.payment.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lk.apexbank.common.error.BusinessRuleException;
import lk.apexbank.common.error.ErrorCode;
import lk.apexbank.common.money.Money;

/**
 * A balance. Change it only through {@link Ledger}, which holds the row lock. The version is a safety net:
 * a write that bypassed the lock fails instead of overwriting another one.
 */
@Entity
@Table(name = "wallet")
public class Wallet {

    /** The system wallet that loans are paid from. */
    public static final UUID LOAN_POOL_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Id
    private UUID id;

    @Column(name = "customer_id")
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private WalletType type;

    @Column(nullable = false)
    private String currency;

    @Column(nullable = false)
    private BigDecimal balance;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Wallet() {
    }

    Wallet(UUID id, UUID customerId, BigDecimal balance, Instant createdAt) {
        this.id = id;
        this.customerId = customerId;
        this.type = customerId == null ? WalletType.SYSTEM : WalletType.CUSTOMER;
        this.currency = Money.CURRENCY;
        this.balance = Money.of(balance);
        this.createdAt = createdAt;
    }

    /** No wallet, the system one included, may go below zero. */
    void debit(BigDecimal amount) {
        if (balance.compareTo(amount) < 0) {
            throw new BusinessRuleException(ErrorCode.INSUFFICIENT_FUNDS, "Insufficient funds");
        }
        balance = balance.subtract(amount);
    }

    void credit(BigDecimal amount) {
        balance = balance.add(amount);
    }

    public UUID getId() {
        return id;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public WalletType getType() {
        return type;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
