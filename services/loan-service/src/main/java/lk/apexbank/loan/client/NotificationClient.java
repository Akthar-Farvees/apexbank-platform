package lk.apexbank.loan.client;

import java.util.UUID;

/** notification-service, as loan-service uses it. */
public interface NotificationClient {

    /** Sends once. A failure is logged and the notification dropped; nothing is thrown. */
    void send(Notification notification);

    record Notification(UUID customerId, String type, String title, String message, UUID referenceId) {

        /** Without the message and the full IDs. */
        @Override
        public String toString() {
            return "Notification[type=" + type + "]";
        }
    }
}
