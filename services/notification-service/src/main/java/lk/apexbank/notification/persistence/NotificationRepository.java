package lk.apexbank.notification.persistence;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lk.apexbank.notification.domain.Notification;
import lk.apexbank.notification.domain.NotificationType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    /** @return 1 if stored, 0 if this event was already stored */
    @Modifying
    @Query(value = """
            INSERT INTO notification (id, customer_id, type, title, message, reference_id, created_at)
            VALUES (:id, :customerId, :type, :title, :message, :referenceId, :createdAt)
            ON CONFLICT (customer_id, type, reference_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfNew(@Param("id") UUID id, @Param("customerId") UUID customerId, @Param("type") String type,
            @Param("title") String title, @Param("message") String message,
            @Param("referenceId") UUID referenceId, @Param("createdAt") Instant createdAt);

    Optional<Notification> findByCustomerIdAndTypeAndReferenceId(UUID customerId, NotificationType type,
            UUID referenceId);

    Page<Notification> findByCustomerId(UUID customerId, Pageable pageable);
}
