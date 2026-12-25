package lk.apexbank.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

class SensitiveLoggingDefaultsTest {

    private static final String LOGGER = "logging.level.org.springframework.web.servlet.mvc.method.annotation";

    private final StandardEnvironment environment = new StandardEnvironment();

    @Test
    void setsTheLoggersToInfo() {
        apply();

        assertThat(environment.getProperty(LOGGER)).isEqualTo("info");
        assertThat(environment.getProperty("logging.level.org.hibernate.orm.core")).isEqualTo("info");
        for (String logger : List.of("software.amazon.awssdk", "io.netty", "org.apache.hc.client5")) {
            assertThat(environment.getProperty("logging.level." + logger)).as(logger).isEqualTo("info");
        }
    }

    @Test
    void givesWayToAnythingAServiceSets() {
        environment.getPropertySources().addLast(new MapPropertySource("service", Map.of(LOGGER, "debug")));

        apply();

        assertThat(environment.getProperty(LOGGER)).isEqualTo("debug");
    }

    private void apply() {
        new SensitiveLoggingDefaults().postProcessEnvironment(environment, new SpringApplication());
    }
}
