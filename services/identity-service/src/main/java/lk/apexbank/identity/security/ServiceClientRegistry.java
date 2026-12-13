package lk.apexbank.identity.security;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lk.apexbank.identity.config.ServiceClientProperties;
import lk.apexbank.identity.domain.PasswordLimits;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** The registered service clients. Only BCrypt hashes of their secrets are kept. */
@Component
public class ServiceClientRegistry {

    public record ServiceClient(String secretHash, List<String> scopes) {
    }

    private static final int MIN_SECRET_LENGTH = 16;

    private final Map<String, ServiceClient> clients;

    public ServiceClientRegistry(ServiceClientProperties properties, PasswordEncoder passwordEncoder) {
        if (properties.serviceClients() == null || properties.serviceClients().isEmpty()) {
            throw new IllegalStateException("No service clients are configured");
        }
        this.clients = properties.serviceClients().entrySet().stream().collect(Collectors.toUnmodifiableMap(
                Map.Entry::getKey, entry -> register(entry.getKey(), entry.getValue(), passwordEncoder)));
    }

    public Optional<ServiceClient> find(String clientId) {
        return Optional.ofNullable(clients.get(clientId));
    }

    private static ServiceClient register(String clientId, ServiceClientProperties.Client client,
            PasswordEncoder passwordEncoder) {
        String secret = client.secret();
        // An unset environment variable arrives here as the literal "${NAME}".
        if (secret == null || secret.startsWith("${") || secret.length() < MIN_SECRET_LENGTH
                || !PasswordLimits.fitsBcrypt(secret)) {
            throw new IllegalStateException("The client secret of " + clientId + " must be set, have at least "
                    + MIN_SECRET_LENGTH + " characters and at most " + PasswordLimits.MAX_BYTES + " bytes");
        }
        return new ServiceClient(passwordEncoder.encode(secret), List.copyOf(client.scopes()));
    }
}
