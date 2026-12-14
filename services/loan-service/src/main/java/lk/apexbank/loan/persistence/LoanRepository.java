package lk.apexbank.loan.persistence;

import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import lk.apexbank.loan.domain.Loan;
import lk.apexbank.loan.domain.LoanStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface LoanRepository extends JpaRepository<Loan, UUID> {

    Optional<Loan> findByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey);

    boolean existsByCustomerIdAndStatusIn(UUID customerId, Collection<LoanStatus> statuses);

    Page<Loan> findByCustomerId(UUID customerId, Pageable pageable);

    /**
     * The loan awaiting payment that was tried longest ago, locked until the transaction ends. Rows another
     * instance has locked are passed over.
     */
    @Query(value = """
            SELECT * FROM loan
            WHERE (status = 'DISBURSEMENT_PENDING' OR (status = 'APPROVED' AND updated_at < :staleBefore))
              AND updated_at < :started
            ORDER BY updated_at, id
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<Loan> claimDue(@Param("started") Instant started, @Param("staleBefore") Instant staleBefore);

    /** Records the outcome of a disbursement attempt, only for a loan still awaiting payment. */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE loan SET status = :status, updated_at = :now, version = version + 1
            WHERE id = :id AND status IN ('APPROVED', 'DISBURSEMENT_PENDING')
            """, nativeQuery = true)
    int recordAttempt(@Param("id") UUID id, @Param("status") String status, @Param("now") Instant now);
}
