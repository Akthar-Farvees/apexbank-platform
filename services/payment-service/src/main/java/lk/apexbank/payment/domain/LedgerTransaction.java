package lk.apexbank.payment.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.springframework.data.domain.Persistable;

/** The header of one movement of money. Only ever inserted; its ID is the payment or disbursement ID. */
@Entity
@Immutable
@Table(name = "ledger_transaction")
public class LedgerTransaction implements Persistable<UUID> {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TransactionType type;

    @Column(name = "reference_id", nullable = false)
    private UUID referenceId;

    @Column(name = "idempotency_key", nullable = false)
    private String idempotencyKey;

    private String note;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected LedgerTransaction() {
    }

    LedgerTransaction(UUID id, TransactionType type, UUID referenceId, String idempotencyKey, String note,
            Instant createdAt) {
        this.id = id;
        this.type = type;
        this.referenceId = referenceId;
        this.idempotencyKey = idempotencyKey;
        this.note = note;
        this.createdAt = createdAt;
    }

    @Override
    public UUID getId() {
        return id;
    }

    /** Saving always inserts, without first looking the assigned ID up. */
    @Override
    public boolean isNew() {
        return true;
    }

    public TransactionType getType() {
        return type;
    }

    public UUID getReferenceId() {
        return referenceId;
    }

    public String getNote() {
        return note;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
