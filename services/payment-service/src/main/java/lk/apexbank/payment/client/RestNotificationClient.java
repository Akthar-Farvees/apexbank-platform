package lk.apexbank.payment.client;

import java.net.http.HttpClient;
import java.time.Duration;
import lk.apexbank.common.client.OutboundHeadersInterceptor;
import lk.apexbank.common.client.ServiceTokenClient;
import lk.apexbank.common.util.Masking;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Always sends with this service's own token: a sender's token could not notify the recipient.
 */
public class RestNotificationClient implements NotificationClient {

    private static final Logger log = LoggerFactory.getLogger(RestNotificationClient.class);

    private final RestClient restClient;
    private final ServiceTokenClient tokens;

    public RestNotificationClient(String baseUrl, Duration timeout, ServiceTokenClient tokens) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(timeout)
                .build());
        factory.setReadTimeout(timeout);
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .requestInterceptor(new OutboundHeadersInterceptor())
                .build();
        this.tokens = tokens;
    }

    @Override
    public void send(Notification notification) {
        try {
            String token = tokens.token();
            restClient.post()
                    .uri("/internal/v1/notifications")
                    .headers(headers -> headers.setBearerAuth(token))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(notification)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RuntimeException ex) {
            // Only the kind of failure: an error response's body could quote the message.
            log.warn("Notification dropped type={} customerId={} referenceId={} cause={}", notification.type(),
                    Masking.id(notification.customerId()), Masking.id(notification.referenceId()),
                    ex.getClass().getSimpleName());
        }
    }
}
