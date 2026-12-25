package lk.apexbank.payment.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;
import software.amazon.awssdk.services.sqs.model.GetQueueUrlResponse;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class SqsNotificationClientTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    @SuppressWarnings("unchecked")
    void sendsTheBodyOfTheHttpRequest() {
        SqsAsyncClient sqs = mock(SqsAsyncClient.class);
        when(sqs.getQueueUrl(any(Consumer.class)))
                .thenReturn(CompletableFuture.completedFuture(GetQueueUrlResponse.builder().queueUrl("url").build()));
        when(sqs.sendMessage(any(Consumer.class)))
                .thenReturn(CompletableFuture.completedFuture(SendMessageResponse.builder().build()));
        var notification = new NotificationClient.Notification(
                UUID.randomUUID(), "LOAN_APPROVED", "title", "message", UUID.randomUUID());

        new SqsNotificationClient(sqs, JSON, "the-queue", Duration.ofSeconds(1)).send(notification);

        ArgumentCaptor<Consumer<SendMessageRequest.Builder>> sent = ArgumentCaptor.forClass(Consumer.class);
        verify(sqs).sendMessage(sent.capture());
        SendMessageRequest.Builder request = SendMessageRequest.builder();
        sent.getValue().accept(request);
        JsonNode body = JSON.readTree(request.build().messageBody());
        assertThat(body.propertyNames())
                .containsExactlyInAnyOrder("customerId", "type", "title", "message", "referenceId");
        assertThat(JSON.treeToValue(body, NotificationClient.Notification.class)).isEqualTo(notification);
    }
}
