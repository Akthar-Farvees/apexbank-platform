package lk.apexbank.notification.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lk.apexbank.common.util.Masking;
import lk.apexbank.notification.persistence.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt", "id");

    private final NotificationRepository notifications;
    private final AuditArchive audit;
    private final TransactionTemplate transactions;

    public NotificationService(NotificationRepository notifications, AuditArchive audit,
            PlatformTransactionManager transactionManager) {
        this.notifications = notifications;
        this.audit = audit;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    /**
     * Stores, audits and sends a notification once per customer, type and reference. A repeat, including
     * one that arrives while the first is still being stored, returns the original.
     */
    public Notification deliver(UUID customerId, NotificationType type, String title, String message,
            UUID referenceId) {
        record Delivery(Notification notification, boolean first) {
        }
        Delivery delivery = transactions.execute(status -> {
            // Waits for a concurrent insert of the same event, then does nothing instead of failing.
            boolean first = notifications.insertIfNew(UUID.randomUUID(), customerId, type.name(), title, message,
                    referenceId, Instant.now().truncatedTo(ChronoUnit.MICROS)) == 1;
            Notification stored = notifications
                    .findByCustomerIdAndTypeAndReferenceId(customerId, type, referenceId)
                    .orElseThrow();
            if (first) {
                audit.record(stored);
            }
            return new Delivery(stored, first);
        });
        // The simulated SMS or email channel, used only once the transaction has committed. The title and
        // message may hold personal data, so they are never logged.
        log.info("{} type={} customerId={} referenceId={}",
                delivery.first() ? "Notification sent" : "Duplicate delivery ignored", type,
                Masking.id(customerId), referenceId);
        return delivery.notification();
    }

    public Page<Notification> newestFor(UUID customerId, int page, int size) {
        return notifications.findByCustomerId(customerId, PageRequest.of(page, size, NEWEST_FIRST));
    }
}
