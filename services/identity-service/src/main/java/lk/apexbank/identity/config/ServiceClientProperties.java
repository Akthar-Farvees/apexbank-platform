package lk.apexbank.identity.config;

import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Services allowed to request tokens. Validated by {@code ServiceClientRegistry}. */
@ConfigurationProperties("apexbank.identity")
public record ServiceClientProperties(Map<String, Client> serviceClients) {

    public record Client(String secret, List<String> scopes) {
        @Override
        public String toString() {
            return "Client[scopes=" + scopes + "]";
        }
    }
}
