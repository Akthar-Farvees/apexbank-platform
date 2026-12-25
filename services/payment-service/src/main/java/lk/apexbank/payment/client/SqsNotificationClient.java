package lk.apexbank.payment.client;

import java.time.Duration;
import java.util.Map;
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
 * The aws profile's way to notification-service: the body of the HTTP request, as a JSON message on its queue.
 * The task role's permission to send replaces the service token.
 */
public class SqsNotificationClient implements NotificationClient {

    private static final Logger log = LoggerFactory.getLogger(SqsNotificationClient.class);

    private final SqsAsyncClient sqs;
    private final JsonMapper json;
    private final String queue;
    private final Duration timeout;
    private volatile String queueUrl;

    public SqsNotificationClient(SqsAsyncClient sqs, JsonMapper json, String queue, Duration timeout) {
        this.sqs = sqs;
        this.json = json;
        this.queue = queue;
        this.timeout = timeout;
    }

    @Override
    public void send(Notification notification) {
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
            dropped(notification, ex);
        } catch (ExecutionException | TimeoutException | RuntimeException ex) {
            dropped(notification, ex);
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

    private <T> T await(java.util.concurrent.CompletableFuture<T> call)
            throws InterruptedException, ExecutionException, TimeoutException {
        return call.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    private static void dropped(Notification notification, Exception ex) {
        // Only the kind of failure: an error's message could quote the body.
        Throwable cause = ex instanceof ExecutionException && ex.getCause() != null ? ex.getCause() : ex;
        log.warn("Notification dropped type={} customerId={} referenceId={} cause={}", notification.type(),
                Masking.id(notification.customerId()), Masking.id(notification.referenceId()),
                cause.getClass().getSimpleName());
    }
}
