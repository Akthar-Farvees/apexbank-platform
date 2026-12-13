package lk.apexbank.identity.domain;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lk.apexbank.identity.config.LockoutProperties;
import lk.apexbank.identity.persistence.AppUserRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The short, row-locked transactions around a password check. */
@Component
public class LoginAttempts {

    /** What is needed to check the password after the lock is released. */
    public record Attempt(UUID userId, String passwordHash, List<String> roles, boolean locked) {
        @Override
        public String toString() {
            return "Attempt[redacted]";
        }
    }

    private final AppUserRepository users;
    private final LockoutProperties lockout;
    private final Clock clock;

    public LoginAttempts(AppUserRepository users, LockoutProperties lockout, Clock clock) {
        this.users = users;
        this.lockout = lockout;
        this.clock = clock;
    }

    @Transactional
    public Optional<Attempt> begin(String email) {
        return users.findForUpdateByEmail(email).map(user -> {
            boolean allowed = user.beginLoginAttempt(lockout.maxAttempts(), lockout.duration(), clock.instant());
            return new Attempt(user.getId(), user.getPasswordHash(), user.getRoles(), !allowed);
        });
    }

    @Transactional
    public void succeeded(UUID userId) {
        users.findForUpdateById(userId).ifPresent(user -> user.loginSucceeded(clock.instant()));
    }
}
