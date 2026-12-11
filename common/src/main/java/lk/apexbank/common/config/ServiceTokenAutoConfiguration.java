package lk.apexbank.common.config;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import lk.apexbank.common.client.ServiceTokenClient;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Active only in services that set {@code apexbank.service-token.client-id}. */
@AutoConfiguration
@ConditionalOnProperty("apexbank.service-token.client-id")
@EnableConfigurationProperties(ServiceTokenProperties.class)
public class ServiceTokenAutoConfiguration {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(3);

    @Bean
    @ConditionalOnMissingBean
    ServiceTokenClient serviceTokenClient(ServiceTokenProperties properties) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        factory.setReadTimeout(READ_TIMEOUT);
        RestClient restClient = RestClient.builder()
                .baseUrl(properties.identityBaseUrl())
                .requestFactory(factory)
                .build();
        return new ServiceTokenClient(restClient, properties.clientId(), properties.clientSecret(),
                properties.refreshMargin(), Clock.systemUTC());
    }
}
