package lk.apexbank.identity.security;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lk.apexbank.identity.domain.PasswordLimits;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;

/** HTTP Basic client authentication. Unknown clients cost one BCrypt comparison, like known ones. */
public class ServiceClientAuthenticationProvider implements AuthenticationProvider {

    private final ServiceClientRegistry registry;
    private final PasswordEncoder passwordEncoder;
    private final String dummyHash;

    public ServiceClientAuthenticationProvider(ServiceClientRegistry registry, PasswordEncoder passwordEncoder) {
        this.registry = registry;
        this.passwordEncoder = passwordEncoder;
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    @Override
    public Authentication authenticate(Authentication authentication) {
        String clientId = authentication.getName();
        String secret = String.valueOf(authentication.getCredentials());
        Optional<ServiceClientRegistry.ServiceClient> client = registry.find(clientId);
        boolean usable = client.isPresent() && PasswordLimits.fitsBcrypt(secret);
        boolean matches = passwordEncoder.matches(usable ? secret : "no-such-secret",
                usable ? client.get().secretHash() : dummyHash);
        if (!usable || !matches) {
            throw new BadCredentialsException("Invalid client credentials");
        }
        return UsernamePasswordAuthenticationToken.authenticated(clientId, null, List.of());
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return UsernamePasswordAuthenticationToken.class.isAssignableFrom(authentication);
    }
}
