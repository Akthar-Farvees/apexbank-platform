package lk.apexbank.identity.domain;

import java.time.Clock;
import java.util.UUID;
import lk.apexbank.common.error.ConflictException;
import lk.apexbank.common.util.Masking;
import lk.apexbank.identity.persistence.AppUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class RegistrationService {

    private static final Logger log = LoggerFactory.getLogger(RegistrationService.class);
    private static final String DUPLICATE = "An account with this email already exists";

    private final AppUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public RegistrationService(AppUserRepository users, PasswordEncoder passwordEncoder, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    public UUID register(String email, String password, String fullName) {
        String normalized = EmailAddresses.normalize(email);
        if (users.existsByEmail(normalized)) {
            throw new ConflictException(DUPLICATE);
        }
        // Hashed before the insert's transaction starts, so no connection is held during BCrypt.
        AppUser user = AppUser.register(normalized, passwordEncoder.encode(password), fullName, clock.instant());
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            // Two registrations of one email can both pass the check above; the unique index decides.
            throw new ConflictException(DUPLICATE);
        }
        log.info("User registered: {}", Masking.id(user.getId()));
        return user.getId();
    }
}
