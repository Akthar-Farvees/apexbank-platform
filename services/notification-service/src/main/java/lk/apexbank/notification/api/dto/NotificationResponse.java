package lk.apexbank.notification.api.dto;

import java.time.Instant;
import java.util.UUID;
import lk.apexbank.notification.domain.Notification;
import lk.apexbank.notification.domain.NotificationType;

public record NotificationResponse(UUID notificationId, UUID customerId, NotificationType type, String title,
        String message, UUID referenceId, Instant createdAt) {

    public static NotificationResponse of(Notification n) {
        return new NotificationResponse(n.getId(), n.getCustomerId(), n.getType(), n.getTitle(), n.getMessage(),
                n.getReferenceId(), n.getCreatedAt());
    }

    /** Without the title and message, which may hold personal data. */
    @Override
    public String toString() {
        return "NotificationResponse[notificationId=" + notificationId + ", type=" + type + "]";
    }
}
