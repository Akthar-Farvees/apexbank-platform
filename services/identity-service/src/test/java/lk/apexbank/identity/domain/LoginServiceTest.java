package lk.apexbank.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lk.apexbank.common.error.AuthFailedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;

class LoginServiceTest {

    private final LoginAttempts attempts = mock(LoginAttempts.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final TokenService tokens = mock(TokenService.class);
    private final UUID userId = UUID.randomUUID();
    private LoginService service;

    @BeforeEach
    void setUp() {
        when(encoder.encode(anyString())).thenReturn("dummy-hash");
        service = new LoginService(attempts, encoder, tokens);
    }

    @Test
    void stillComparesOneHashForAnUnknownEmail() {
        when(attempts.begin("nobody@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.login("Nobody@Example.com", "pw")).isInstanceOf(AuthFailedException.class);

        verify(encoder).matches("pw", "dummy-hash");
    }

    @Test
    void refusesALockedAccountEvenWithTheRightPasswordAndSameMessage() {
        attempt(true);
        when(encoder.matches("pw", "hash")).thenReturn(true);

        assertThatThrownBy(() -> service.login("a@example.com", "pw"))
                .isInstanceOf(AuthFailedException.class).hasMessage("Invalid email or password");
        verify(attempts, never()).succeeded(any());
    }

    @Test
    void refusesAWrongPassword() {
        attempt(false);

        assertThatThrownBy(() -> service.login("a@example.com", "pw"))
                .isInstanceOf(AuthFailedException.class).hasMessage("Invalid email or password");
        verify(attempts, never()).succeeded(any());
    }

    @Test
    void issuesATokenAndClearsTheCountOnSuccess() {
        attempt(false);
        when(encoder.matches("pw", "hash")).thenReturn(true);
        when(tokens.userToken(userId, List.of("CUSTOMER"))).thenReturn(new IssuedToken("jwt", 900));

        assertThat(service.login("a@example.com", "pw").value()).isEqualTo("jwt");

        ArgumentCaptor<UUID> cleared = ArgumentCaptor.forClass(UUID.class);
        verify(attempts).succeeded(cleared.capture());
        assertThat(cleared.getValue()).isEqualTo(userId);
    }

    private void attempt(boolean locked) {
        when(attempts.begin("a@example.com"))
                .thenReturn(Optional.of(new LoginAttempts.Attempt(userId, "hash", List.of("CUSTOMER"), locked)));
    }
}
