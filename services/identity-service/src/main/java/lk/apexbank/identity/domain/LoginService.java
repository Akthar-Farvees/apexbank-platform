package lk.apexbank.identity.domain;

import java.util.Optional;
import java.util.UUID;
import lk.apexbank.common.error.AuthFailedException;
import lk.apexbank.common.util.Masking;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Checks credentials. An unknown email, a wrong password and a locked account give the same response, and
 * each performs one BCrypt comparison so that they also take about the same time.
 */
@Service
public class LoginService {

    private static final Logger log = LoggerFactory.getLogger(LoginService.class);
    private static final String FAILED = "Invalid email or password";

    private final LoginAttempts attempts;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokens;
    private final String dummyHash;

    public LoginService(LoginAttempts attempts, PasswordEncoder passwordEncoder, TokenService tokens) {
        this.attempts = attempts;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    public IssuedToken login(String email, String password) {
        Optional<LoginAttempts.Attempt> found = attempts.begin(EmailAddresses.normalize(email));
        if (found.isEmpty()) {
            passwordEncoder.matches(password, dummyHash);
            throw new AuthFailedException(FAILED);
        }
        LoginAttempts.Attempt attempt = found.get();
        boolean matches = passwordEncoder.matches(password, attempt.passwordHash());
        if (attempt.locked()) {
            log.info("Login refused, account locked: {}", Masking.id(attempt.userId()));
            throw new AuthFailedException(FAILED);
        }
        if (!matches) {
            log.info("Login failed, wrong password: {}", Masking.id(attempt.userId()));
            throw new AuthFailedException(FAILED);
        }
        attempts.succeeded(attempt.userId());
        return tokens.userToken(attempt.userId(), attempt.roles());
    }
}
