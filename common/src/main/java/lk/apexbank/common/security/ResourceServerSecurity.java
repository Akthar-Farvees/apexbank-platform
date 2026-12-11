package lk.apexbank.common.security;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

/**
 * The resource-server settings every servlet service shares. A service that declares its own
 * {@code SecurityFilterChain} must call {@link #apply} on it and then add its authorization rules.
 */
public class ResourceServerSecurity {

    private final JwtAuthenticationConverter jwtAuthenticationConverter;
    private final AuthenticationEntryPoint entryPoint;
    private final AccessDeniedHandler accessDeniedHandler;

    public ResourceServerSecurity(JwtAuthenticationConverter jwtAuthenticationConverter,
            AuthenticationEntryPoint entryPoint, AccessDeniedHandler accessDeniedHandler) {
        this.jwtAuthenticationConverter = jwtAuthenticationConverter;
        this.entryPoint = entryPoint;
        this.accessDeniedHandler = accessDeniedHandler;
    }

    public HttpSecurity apply(HttpSecurity http) {
        return http
                // CSRF is disabled because these APIs are stateless and authenticate with a bearer token
                // that a browser never attaches by itself, so there is no ambient credential to abuse.
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .oauth2ResourceServer(server -> server
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)))
                .addFilterAfter(new ServiceTokenRejectionFilter(entryPoint), BearerTokenAuthenticationFilter.class);
    }
}
