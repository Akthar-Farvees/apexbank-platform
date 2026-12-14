package lk.apexbank.payment.persistence;

import java.util.List;
import java.util.UUID;
import lk.apexbank.payment.domain.HistoryItem;
import lk.apexbank.payment.domain.LedgerEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

    List<LedgerEntry> findByTransactionId(UUID transactionId);

    @Query(value = """
            select new lk.apexbank.payment.domain.HistoryItem(
                t.id, t.type, e.direction, e.amount, t.referenceId, e.createdAt)
            from LedgerEntry e join LedgerTransaction t on t.id = e.transactionId
            where e.walletId = :walletId
            order by e.createdAt desc, e.id desc
            """, countQuery = "select count(e) from LedgerEntry e where e.walletId = :walletId")
    Page<HistoryItem> history(@Param("walletId") UUID walletId, Pageable pageable);
}
