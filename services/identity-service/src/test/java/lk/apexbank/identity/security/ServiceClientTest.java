package lk.apexbank.identity.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import lk.apexbank.identity.config.ServiceClientProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;

class ServiceClientTest {

    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final String secret = UUID.randomUUID().toString();

    @Test
    void stillComparesOneHashForAnUnknownClient() {
        when(encoder.encode(anyString())).thenReturn("client-hash", "client-hash", "dummy-hash");
        var provider = new ServiceClientAuthenticationProvider(registry(secret), encoder);
        // The registry encoded one secret; the next encode call is the provider's dummy hash.

        assertThatThrownBy(() -> provider.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated("intruder", "guess")))
                .isInstanceOf(BadCredentialsException.class);

        verify(encoder).matches(anyString(), any());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "too-short", "${LOAN_SERVICE_CLIENT_SECRET}",
            "0123456789012345678901234567890123456789012345678901234567890123456789012"})
    void failsFastOnAnUnusableSecret(String unusable) {
        assertThatThrownBy(() -> registry(unusable)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("loan-service");
    }

    @Test
    void failsFastWithoutClients() {
        assertThatThrownBy(() -> new ServiceClientRegistry(new ServiceClientProperties(Map.of()), encoder))
                .hasMessageContaining("No service clients");
    }

    @Test
    void keepsOnlyTheHash() {
        when(encoder.encode(secret)).thenReturn("client-hash");

        var client = registry(secret).find("loan-service").orElseThrow();

        assertThat(client.toString()).doesNotContain(secret);
        assertThat(client.secretHash()).isEqualTo("client-hash");
        assertThat(new ServiceClientProperties.Client(secret, List.of()).toString()).doesNotContain(secret);
    }

    private ServiceClientRegistry registry(String value) {
        return new ServiceClientRegistry(new ServiceClientProperties(Map.of("loan-service",
                new ServiceClientProperties.Client(value, List.of("payments:disburse")))), encoder);
    }
}
