package lk.apexbank.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.UUID;
import lk.apexbank.common.error.ForbiddenException;
import lk.apexbank.common.error.UnauthenticatedException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class CurrentUserTest {

    private final CurrentUser currentUser = new CurrentUser();

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void failsWithoutAuthentication() {
        assertThatThrownBy(currentUser::subject).isInstanceOf(UnauthenticatedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"svc:loan-service", "not-a-uuid"})
    void refusesUserIdForNonUserSubjects(String subject) {
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(
                Jwt.withTokenValue("t").header("alg", "RS256").subject(subject).build()));

        assertThatThrownBy(currentUser::userId).isInstanceOf(UnauthenticatedException.class);
        assertThat(currentUser.roles()).isEmpty();
    }

    @Test
    void ownershipGuardAllowsOnlyTheOwner() {
        UUID owner = UUID.randomUUID();
        CurrentUser user = mock(CurrentUser.class);
        when(user.userId()).thenReturn(owner);
        OwnershipGuard guard = new OwnershipGuard(user);

        assertThatCode(() -> guard.requireOwner(owner)).doesNotThrowAnyException();
        assertThatThrownBy(() -> guard.requireOwner(UUID.randomUUID())).isInstanceOf(ForbiddenException.class);
    }
}
