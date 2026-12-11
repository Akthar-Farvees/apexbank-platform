package lk.apexbank.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import lk.apexbank.common.client.ServiceTokenClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ServiceTokenAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ServiceTokenAutoConfiguration.class));

    @Test
    void staysOffWithoutAClientId() {
        runner.run(context -> assertThat(context).doesNotHaveBean(ServiceTokenClient.class));
    }

    @Test
    void createsClientWithoutExposingTheSecret() {
        String secret = UUID.randomUUID().toString();
        runner.withPropertyValues("apexbank.service-token.client-id=loan-service",
                        "apexbank.service-token.client-secret=" + secret)
                .run(context -> {
                    assertThat(context).hasSingleBean(ServiceTokenClient.class);
                    assertThat(context.getBean(ServiceTokenProperties.class).toString()).doesNotContain(secret);
                });
    }

    @Test
    void failsFastWithoutASecret() {
        runner.withPropertyValues("apexbank.service-token.client-id=loan-service")
                .run(context -> assertThat(context).hasFailed());
    }
}
