package lk.apexbank.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import lk.apexbank.gateway.config.GatewayProperties;
import lk.apexbank.gateway.support.GatewayTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = {
        "GATEWAY_LOGIN_LIMIT_PER_MINUTE=7",
        "GATEWAY_REGISTER_LIMIT_PER_MINUTE=3",
        "GATEWAY_USER_RATE_PER_SECOND=11",
        "GATEWAY_USER_BURST=22"})
class GatewayLimitPropertiesTest extends GatewayTestBase {

    @Autowired
    private GatewayProperties properties;

    @Test
    void everyLimitCanBeOverriddenFromTheEnvironment() {
        var limits = properties.rateLimit();

        assertThat(limits.login().perMinute()).isEqualTo(7);
        assertThat(limits.register().perMinute()).isEqualTo(3);
        assertThat(limits.user().perSecond()).isEqualTo(11);
        assertThat(limits.user().capacity()).isEqualTo(22);
    }
}
