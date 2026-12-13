package lk.apexbank.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** A registered customer. The ID doubles as the customer ID and the JWT {@code sub}. */
@Entity
@Table(name = "app_user")
public class AppUser {

    public static final String CUSTOMER_ROLE = "CUSTOMER";

    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Column(nullable = false)
    private String roles;

    @Column(name = "failed_login_count", nullable = false)
    private int failedLoginCount;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AppUser() {
    }

    public static AppUser register(String email, String passwordHash, String fullName, Instant now) {
        AppUser user = new AppUser();
        user.id = UUID.randomUUID();
        user.email = email;
        user.passwordHash = passwordHash;
        user.fullName = fullName;
        user.roles = CUSTOMER_ROLE;
        user.createdAt = now;
        user.updatedAt = now;
        return user;
    }

    /**
     * Counts a login attempt before the password is checked, so parallel guesses cannot exceed the limit.
     * The attempt that reaches the limit locks the account; {@link #loginSucceeded} undoes that.
     *
     * @return false if the account is locked and the password must not be accepted
     */
    public boolean beginLoginAttempt(int maxAttempts, Duration lockDuration, Instant now) {
        if (lockedUntil != null) {
            if (now.isBefore(lockedUntil)) {
                return false;
            }
            lockedUntil = null;
            failedLoginCount = 0;
        }
        failedLoginCount++;
        if (failedLoginCount >= maxAttempts) {
            lockedUntil = now.plus(lockDuration);
        }
        updatedAt = now;
        return true;
    }

    public void loginSucceeded(Instant now) {
        failedLoginCount = 0;
        lockedUntil = null;
        updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getFullName() {
        return fullName;
    }

    public List<String> getRoles() {
        return Arrays.asList(roles.split(","));
    }

    public int getFailedLoginCount() {
        return failedLoginCount;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }
}
