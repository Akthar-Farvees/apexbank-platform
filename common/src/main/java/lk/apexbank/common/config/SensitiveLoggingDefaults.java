package lk.apexbank.common.config;

import java.util.Map;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Keeps request values out of the logs when someone turns on DEBUG to troubleshoot. These loggers print
 * them: Spring MVC quotes rejected values and request bodies, Hibernate dumps whole entities, and the AWS SDK
 * with its HTTP clients (Netty and Apache) prints message bodies, secrets and session tokens.
 *
 * <p>They are only defaults, with the lowest precedence. A service that really wants one of them at DEBUG
 * sets that same logger name itself; setting a parent such as {@code root} is deliberately not enough.
 */
public class SensitiveLoggingDefaults implements EnvironmentPostProcessor {

    static final Map<String, Object> DEFAULTS = Map.of(
            "logging.level.org.springframework.web.servlet.mvc.method.annotation", "info",
            "logging.level.org.hibernate.orm.core", "info",
            "logging.level.software.amazon.awssdk", "info",
            "logging.level.io.netty", "info",
            "logging.level.org.apache.hc.client5", "info");

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        environment.getPropertySources().addLast(new MapPropertySource("apexBankLoggingDefaults", DEFAULTS));
    }
}
