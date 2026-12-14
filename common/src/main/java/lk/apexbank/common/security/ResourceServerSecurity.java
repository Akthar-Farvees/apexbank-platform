package lk.apexbank.common.security;

import lk.apexbank.common.error.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;

/**
 * The resource-server settings every servlet service shares. A service that declares its own
 * {@code SecurityFilterChain} must call {@link #apply} on it and then add its authorization rules.
 */
public class ResourceServerSecurity {

    private static final Logger log = LoggerFactory.getLogger(ResourceServerSecurity.class);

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
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter))
                        .withObjectPostProcessor(new ObjectPostProcessor<BearerTokenAuthenticationFilter>() {
                            @Override
                            public <T extends BearerTokenAuthenticationFilter> T postProcess(T filter) {
                                filter.setAuthenticationFailureHandler(bearerFailureHandler());
                                return filter;
                            }
                        }))
                .addFilterAfter(new ServiceTokenRejectionFilter(entryPoint), BearerTokenAuthenticationFilter.class);
    }

    /**
     * A bad token is a 401. Signing keys that cannot be fetched are not the caller's fault: that is a 503,
     * where Spring Security would otherwise let the exception escape the filter chain.
     */
    private AuthenticationFailureHandler bearerFailureHandler() {
        return (request, response, failure) -> {
            if (failure instanceof AuthenticationServiceException) {
                log.error("Could not validate a token: signing keys are unavailable", failure);
                ProblemDetailWriter.write(request, response, ErrorCode.DOWNSTREAM_UNAVAILABLE,
                        "A required service is unavailable");
            } else {
                entryPoint.commence(request, response, failure);
            }
        };
    }
}
