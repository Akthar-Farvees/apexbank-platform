package lk.apexbank.payment.persistence;

import java.util.Optional;
import java.util.UUID;
import lk.apexbank.payment.domain.LedgerTransaction;
import lk.apexbank.payment.domain.TransactionType;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerTransactionRepository extends JpaRepository<LedgerTransaction, UUID> {

    Optional<LedgerTransaction> findByTypeAndReferenceId(TransactionType type, UUID referenceId);
}
