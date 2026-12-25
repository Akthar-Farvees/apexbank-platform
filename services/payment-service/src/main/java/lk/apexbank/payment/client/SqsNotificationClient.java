package lk.apexbank.payment.client;

import java.time.Duration;
import lk.apexbank.common.messaging.SqsNotificationSender;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * The aws profile's way to notification-service: the body of the HTTP request, as a message on its queue.
 * The task role's permission to send replaces the service token.
 */
public class SqsNotificationClient implements NotificationClient {

    private final SqsNotificationSender sender;

    public SqsNotificationClient(SqsAsyncClient sqs, JsonMapper json, String queue, Duration timeout) {
        this.sender = new SqsNotificationSender(sqs, json, queue, timeout);
    }

    @Override
    public void send(Notification notification) {
        sender.send(notification, notification.type(), notification.customerId(), notification.referenceId());
    }
}
