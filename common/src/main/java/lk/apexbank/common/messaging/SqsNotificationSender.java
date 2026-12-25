package lk.apexbank.common.messaging;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lk.apexbank.common.util.Masking;
import lk.apexbank.common.web.CorrelationId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;
import software.amazon.awssdk.services.sqs.model.MessageAttributeValue;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends a notification to a named queue as a JSON message, with the correlation ID as an attribute. It sends
 * once: a failure or a timeout is logged, with masked IDs, and the notification dropped.
 */
public class SqsNotificationSender {

    private static final Logger log = LoggerFactory.getLogger(SqsNotificationSender.class);

    private final SqsAsyncClient sqs;
    private final JsonMapper json;
    private final String queue;
    private final Duration timeout;
    private volatile String queueUrl;

    public SqsNotificationSender(SqsAsyncClient sqs, JsonMapper json, String queue, Duration timeout) {
        this.sqs = sqs;
        this.json = json;
        this.queue = queue;
        this.timeout = timeout;
    }

    /**
     * Never throws.
     *
     * @param notification the message body; only the other arguments are ever logged
     */
    public void send(Object notification, String type, UUID customerId, UUID referenceId) {
        try {
            String body = json.writeValueAsString(notification);
            String url = queueUrl();
            MessageAttributeValue correlationId = MessageAttributeValue.builder()
                    .dataType("String")
                    .stringValue(CorrelationId.currentOrNew())
                    .build();
            await(sqs.sendMessage(request -> request.queueUrl(url)
                    .messageBody(body)
                    .messageAttributes(Map.of(CorrelationId.HEADER, correlationId))));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            dropped(type, customerId, referenceId, ex);
        } catch (ExecutionException | TimeoutException | RuntimeException ex) {
            dropped(type, customerId, referenceId, ex);
        }
    }

    private String queueUrl() throws InterruptedException, ExecutionException, TimeoutException {
        String url = queueUrl;
        if (url == null) {
            url = await(sqs.getQueueUrl(request -> request.queueName(queue))).queueUrl();
            queueUrl = url;
        }
        return url;
    }

    private <T> T await(CompletableFuture<T> call)
            throws InterruptedException, ExecutionException, TimeoutException {
        return call.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    private static void dropped(String type, UUID customerId, UUID referenceId, Exception ex) {
        // Only the kind of failure: an error's message could quote the body.
        Throwable cause = ex instanceof ExecutionException && ex.getCause() != null ? ex.getCause() : ex;
        log.warn("Notification dropped type={} customerId={} referenceId={} cause={}", type,
                Masking.id(customerId), Masking.id(referenceId),
                cause.getClass().getSimpleName());
    }
}
