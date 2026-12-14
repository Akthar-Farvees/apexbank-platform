package lk.apexbank.customer.persistence;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lk.apexbank.customer.domain.Customer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CustomerRepository extends JpaRepository<Customer, UUID> {

    /** Atomic, so that two first-time saves of one profile cannot collide on the primary key. */
    @Modifying
    @Query(value = """
            INSERT INTO customer (customer_id, full_name, phone, nic, address, kyc_status, created_at, updated_at)
            VALUES (:id, :fullName, :phone, :nic, :address, 'NOT_SUBMITTED', :now, :now)
            ON CONFLICT (customer_id) DO NOTHING
            """, nativeQuery = true)
    void insertIfAbsent(@Param("id") UUID id, @Param("fullName") String fullName, @Param("phone") String phone,
            @Param("nic") String nic, @Param("address") String address, @Param("now") Instant now);

    /** Locks the row, so that a KYC check cannot interleave with a change of NIC. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Customer c where c.customerId = :id")
    Optional<Customer> findForUpdate(@Param("id") UUID id);

    @Query("""
            select count(c) > 0 from Customer c
            where upper(c.nic) = upper(:nic) and c.customerId <> :id
              and c.kycStatus = lk.apexbank.customer.domain.KycStatus.VERIFIED
            """)
    boolean isVerifiedForAnotherCustomer(@Param("nic") String nic, @Param("id") UUID id);
}
