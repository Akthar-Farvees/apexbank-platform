package lk.apexbank.payment.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lk.apexbank.payment.domain.Wallet;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WalletRepository extends JpaRepository<Wallet, UUID> {

    Optional<Wallet> findByCustomerId(UUID customerId);

    /** The ID alone: loading the wallet before locking it would leave a stale copy in the session. */
    @Query("select w.id from Wallet w where w.customerId = :customerId")
    Optional<UUID> findIdByCustomerId(@Param("customerId") UUID customerId);

    @Modifying
    @Query(value = """
            INSERT INTO wallet (id, customer_id, type, currency, balance, version, created_at)
            VALUES (:id, :customerId, 'CUSTOMER', 'LKR', 0, 0, :createdAt)
            ON CONFLICT (customer_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("customerId") UUID customerId,
            @Param("createdAt") Instant createdAt);

    /** Locks the rows in ascending ID order until the transaction ends. */
    @Query(value = "SELECT * FROM wallet WHERE id IN (:ids) ORDER BY id FOR UPDATE", nativeQuery = true)
    List<Wallet> lockInIdOrder(@Param("ids") List<UUID> ids);
}
