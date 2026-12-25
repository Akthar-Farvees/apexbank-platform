package lk.apexbank.payment.config;

import lk.apexbank.common.client.ServiceTokenClient;
import lk.apexbank.common.web.MdcTaskDecorator;
import lk.apexbank.payment.client.NotificationClient;
import lk.apexbank.payment.client.RestNotificationClient;
import lk.apexbank.payment.client.SqsNotificationClient;
import lk.apexbank.payment.domain.PaymentEventListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@EnableAsync
@EnableConfigurationProperties(PaymentProperties.class)
public class PaymentConfig {

    private static final Logger log = LoggerFactory.getLogger(PaymentConfig.class);

    @Bean
    @Profile("!aws")
    NotificationClient notificationClient(@Value("${apexbank.clients.notification.base-url}") String baseUrl,
            PaymentProperties properties, ServiceTokenClient tokens) {
        return new RestNotificationClient(baseUrl, properties.notifications().timeout(), tokens);
    }

    @Bean
    @Profile("aws")
    NotificationClient queueNotificationClient(SqsAsyncClient sqs, JsonMapper json,
            @Value("${apexbank.notifications.queue}") String queue, PaymentProperties properties) {
        return new SqsNotificationClient(sqs, json, queue, properties.notifications().timeout());
    }

    /**
     * Virtual threads with a bound on both concurrency and backlog. A full queue drops the notification:
     * it must never run on, or block, the thread that is answering a payment.
     */
    @Bean(PaymentEventListener.EXECUTOR)
    ThreadPoolTaskExecutor notificationExecutor(PaymentProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.notifications().concurrency());
        executor.setMaxPoolSize(properties.notifications().concurrency());
        executor.setQueueCapacity(properties.notifications().queueCapacity());
        executor.setAllowCoreThreadTimeOut(true);
        executor.setThreadFactory(Thread.ofVirtual().name("notify-", 0).factory());
        executor.setTaskDecorator(new MdcTaskDecorator());
        executor.setRejectedExecutionHandler((task, pool) ->
                log.warn("Notification dropped: the send queue is full"));
        return executor;
    }
}
