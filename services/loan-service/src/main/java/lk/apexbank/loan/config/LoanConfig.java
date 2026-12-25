package lk.apexbank.loan.config;

import lk.apexbank.common.client.ServiceTokenClient;
import lk.apexbank.common.web.MdcTaskDecorator;
import lk.apexbank.loan.client.NotificationClient;
import lk.apexbank.loan.client.ResilientCall;
import lk.apexbank.loan.client.RestCustomerClient;
import lk.apexbank.loan.client.RestNotificationClient;
import lk.apexbank.loan.client.RestPaymentClient;
import lk.apexbank.loan.client.SqsNotificationClient;
import lk.apexbank.loan.domain.CustomerClient;
import lk.apexbank.loan.domain.LoanEventListener;
import lk.apexbank.loan.domain.PaymentClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@EnableAsync
@EnableScheduling
@EnableConfigurationProperties(LoanProperties.class)
public class LoanConfig {

    private static final Logger log = LoggerFactory.getLogger(LoanConfig.class);

    @Bean
    ResilientCall customerCalls(LoanProperties properties) {
        return new ResilientCall("customer-service", properties.calls());
    }

    @Bean
    ResilientCall paymentCalls(LoanProperties properties) {
        return new ResilientCall("payment-service", properties.calls());
    }

    @Bean
    CustomerClient customerClient(@Value("${apexbank.clients.customer.base-url}") String baseUrl,
            LoanProperties properties, ResilientCall customerCalls) {
        return new RestCustomerClient(baseUrl, properties.calls(), customerCalls);
    }

    @Bean
    PaymentClient paymentClient(@Value("${apexbank.clients.payment.base-url}") String baseUrl,
            LoanProperties properties, ResilientCall paymentCalls, ServiceTokenClient tokens) {
        return new RestPaymentClient(baseUrl, properties.calls(), paymentCalls, tokens);
    }

    @Bean
    @Profile("!aws")
    NotificationClient notificationClient(@Value("${apexbank.clients.notification.base-url}") String baseUrl,
            LoanProperties properties, ServiceTokenClient tokens) {
        return new RestNotificationClient(baseUrl, properties.notifications().timeout(), tokens);
    }

    @Bean
    @Profile("aws")
    NotificationClient queueNotificationClient(SqsAsyncClient sqs, JsonMapper json,
            @Value("${apexbank.notifications.queue}") String queue, LoanProperties properties) {
        return new SqsNotificationClient(sqs, json, queue, properties.notifications().timeout());
    }

    /**
     * Virtual threads with a bound on both concurrency and backlog. A full queue drops the notification:
     * it must never run on, or block, the thread that is answering an application.
     */
    @Bean(LoanEventListener.EXECUTOR)
    ThreadPoolTaskExecutor notificationExecutor(LoanProperties properties) {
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
