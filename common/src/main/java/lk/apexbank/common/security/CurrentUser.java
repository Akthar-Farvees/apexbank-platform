package lk.apexbank.common.security;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lk.apexbank.common.error.UnauthenticatedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Reads the caller's identity from the validated JWT. */
public class CurrentUser {

    public String subject() {
        return jwt().getSubject();
    }

    /** The customer ID of a user token. Fails for service tokens. */
    public UUID userId() {
        String subject = subject();
        if (Subjects.isService(subject)) {
            throw new UnauthenticatedException("A user token is required");
        }
        try {
            return UUID.fromString(subject);
        } catch (IllegalArgumentException ex) {
            throw new UnauthenticatedException("A user token is required");
        }
    }

    public List<String> roles() {
        return Optional.ofNullable(jwt().getClaimAsStringList("roles")).orElseGet(List::of);
    }

    private Jwt jwt() {
        if (SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken token) {
            return token.getToken();
        }
        throw new UnauthenticatedException("Authentication is required");
    }
}
