package lk.apexbank.common.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;
import software.amazon.awssdk.services.sqs.model.GetQueueUrlRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueUrlResponse;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class SqsNotificationSenderTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final SqsAsyncClient sqs = mock(SqsAsyncClient.class);
    private final List<SendMessageRequest> sent = new ArrayList<>();
    private final SqsNotificationSender sender =
            new SqsNotificationSender(sqs, JSON, "the-queue", Duration.ofMillis(200));
    private final Message notification =
            new Message(UUID.randomUUID(), "LOAN_APPROVED", "SecretMessage-zq", UUID.randomUUID());

    private record Message(UUID customerId, String type, String message, UUID referenceId) {
    }

    @BeforeEach
    void queue() {
        when(sqs.getQueueUrl(any(Consumer.class))).thenAnswer(call -> {
            Consumer<GetQueueUrlRequest.Builder> consumer = call.getArgument(0);
            var request = GetQueueUrlRequest.builder();
            consumer.accept(request);
            assertThat(request.build().queueName()).isEqualTo("the-queue");
            return CompletableFuture.completedFuture(GetQueueUrlResponse.builder().queueUrl("url").build());
        });
        answerSends(CompletableFuture.completedFuture(SendMessageResponse.builder().build()));
    }

    @Test
    void sendsTheBodyOfTheHttpRequestWithTheCorrelationId() {
        MDC.put("correlationId", "c-1");
        try {
            send();
            send();
        } finally {
            MDC.remove("correlationId");
        }

        verify(sqs, times(1)).getQueueUrl(any(Consumer.class));
        assertThat(sent).hasSize(2);
        SendMessageRequest request = sent.getFirst();
        assertThat(request.queueUrl()).isEqualTo("url");
        assertThat(request.messageAttributes().get("X-Correlation-Id").stringValue()).isEqualTo("c-1");
        JsonNode body = JSON.readTree(request.messageBody());
        assertThat(body.propertyNames())
                .containsExactlyInAnyOrder("customerId", "type", "message", "referenceId");
        assertThat(body.get("customerId").asString()).isEqualTo(notification.customerId().toString());
        assertThat(body.get("type").asString()).isEqualTo("LOAN_APPROVED");
        assertThat(body.get("message").asString()).isEqualTo("SecretMessage-zq");
        assertThat(body.get("referenceId").asString()).isEqualTo(notification.referenceId().toString());
    }

    @Test
    void dropsAndLogsAFailedSendWithoutItsContent(CapturedOutput output) {
        answerSends(CompletableFuture.failedFuture(new IllegalStateException("quotes SecretMessage-zq")));

        assertThatCode(() -> send()).doesNotThrowAnyException();

        assertThat(output.getAll())
                .contains("Notification dropped type=LOAN_APPROVED", "cause=IllegalStateException")
                .doesNotContain("SecretMessage-zq", notification.customerId().toString());
    }

    @Test
    void givesUpOnASendThatTakesTooLong(CapturedOutput output) {
        answerSends(new CompletableFuture<>());

        send();

        assertThat(output.getAll()).contains("cause=TimeoutException");
    }

    @Test
    void asksForTheQueueAgainAfterAFailedLookup() {
        when(sqs.getQueueUrl(any(Consumer.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException()))
                .thenReturn(CompletableFuture.completedFuture(GetQueueUrlResponse.builder().queueUrl("url").build()));

        send();
        verify(sqs, never()).sendMessage(any(Consumer.class));
        send();

        assertThat(sent).hasSize(1);
    }

    private void send() {
        sender.send(notification, notification.type(), notification.customerId(), notification.referenceId());
    }

    private void answerSends(CompletableFuture<SendMessageResponse> answer) {
        doAnswer(call -> {
            Consumer<SendMessageRequest.Builder> consumer = call.getArgument(0);
            var request = SendMessageRequest.builder();
            consumer.accept(request);
            sent.add(request.build());
            return answer;
        }).when(sqs).sendMessage(any(Consumer.class));
    }
}
