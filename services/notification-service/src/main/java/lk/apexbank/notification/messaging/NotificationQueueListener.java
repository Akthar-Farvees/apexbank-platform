package lk.apexbank.notification.messaging;

import io.awspring.cloud.sqs.annotation.SqsListener;
import jakarta.validation.Validator;
import lk.apexbank.common.web.CorrelationId;
import lk.apexbank.notification.api.dto.NotificationRequest;
import lk.apexbank.notification.domain.NotificationService;
import lk.apexbank.notification.domain.NotificationType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.context.annotation.Profile;
import org.springframework.messaging.Message;
import org.springframework.stereotype.Component;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

/**
 * Takes what the HTTP endpoint takes, from the queue. Who may send is decided by IAM. A message is deleted
 * only when this returns: after a failure SQS delivers it again, and after 3 receives moves it to the
 * dead-letter queue.
 */
@Component
@Profile("aws")
public class NotificationQueueListener {

    private static final Logger log = LoggerFactory.getLogger(NotificationQueueListener.class);

    private final NotificationService notifications;
    private final Validator validator;
    private final ObjectReader reader;

    public NotificationQueueListener(NotificationService notifications, Validator validator, JsonMapper json) {
        this.notifications = notifications;
        this.validator = validator;
        this.reader = json.readerFor(NotificationRequest.class)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    @SqsListener("${apexbank.notifications.queue}")
    public void on(Message<String> message) {
        String messageId = String.valueOf(message.getHeaders().getId());
        Object correlationId = message.getHeaders().get(CorrelationId.HEADER);
        MDC.put(CorrelationId.MDC_KEY, correlationId == null ? messageId : correlationId.toString());
        try {
            NotificationRequest request = reader.readValue(message.getPayload());
            if (request == null || !validator.validate(request).isEmpty()) {
                throw new IllegalArgumentException("Not a valid notification");
            }
            notifications.deliverMessage(messageId, request.customerId(), NotificationType.valueOf(request.type()),
                    request.title(), request.message(), request.referenceId());
        } catch (RuntimeException ex) {
            // Only the kind of failure: a parser's or database's message could quote the body.
            log.warn("Message not handled messageId={} cause={}", messageId, ex.getClass().getSimpleName());
            throw new IllegalStateException("Message not handled");
        } finally {
            MDC.remove(CorrelationId.MDC_KEY);
        }
    }
}
