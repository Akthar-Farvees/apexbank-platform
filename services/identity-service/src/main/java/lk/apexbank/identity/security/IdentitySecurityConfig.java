package lk.apexbank.identity.security;

import java.util.List;
import lk.apexbank.common.error.ErrorCode;
import lk.apexbank.common.security.ProblemAuthenticationEntryPoint;
import lk.apexbank.common.security.ResourceServerSecurity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class IdentitySecurityConfig {

    static final String SERVICE_TOKENS_PATH = "/internal/v1/service-tokens";

    private static final RequestMatcher PUBLIC_ENDPOINTS = new OrRequestMatcher(
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/v1/auth/register"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/v1/auth/login"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/.well-known/jwks.json"));

    /** identity-service verifies with its own public key, and applies the validators every service uses. */
    @Bean
    JwtDecoder jwtDecoder(JwtKeyProvider keys, List<OAuth2TokenValidator<Jwt>> validators) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(keys.publicKey()).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithValidators(validators));
        return decoder;
    }

    /** Client credentials only: a bearer token is not accepted here. */
    @Bean
    @Order(1)
    SecurityFilterChain serviceTokenChain(HttpSecurity http, ServiceClientRegistry registry,
            PasswordEncoder passwordEncoder) throws Exception {
        ProblemAuthenticationEntryPoint entryPoint = new ProblemAuthenticationEntryPoint(
                ErrorCode.AUTH_FAILED, "Invalid client credentials", "Basic realm=\"apexbank-internal\"");
        return http
                .securityMatcher(SERVICE_TOKENS_PATH)
                // CSRF is disabled: callers are services sending credentials explicitly on each request,
                // with no session or cookie that a browser could be tricked into using.
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authenticationManager(new ProviderManager(
                        new ServiceClientAuthenticationProvider(registry, passwordEncoder)))
                .httpBasic(basic -> basic.authenticationEntryPoint(entryPoint))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPoint))
                .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
                .build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain apiChain(HttpSecurity http, ResourceServerSecurity security,
            @Value("${springdoc.api-docs.enabled:false}") boolean apiDocsEnabled) throws Exception {
        // Public endpoints ignore the Authorization header, so a stale token left in a client cannot
        // turn a login or registration into a 401.
        BearerTokenResolver headerToken = new DefaultBearerTokenResolver();
        return security.apply(http)
                .oauth2ResourceServer(server -> server.bearerTokenResolver(
                        request -> PUBLIC_ENDPOINTS.matches(request) ? null : headerToken.resolve(request)))
                .authorizeHttpRequests(requests -> {
                    requests.requestMatchers(PUBLIC_ENDPOINTS).permitAll();
                    requests.requestMatchers("/actuator/health", "/actuator/health/**").permitAll();
                    if (apiDocsEnabled) {
                        requests.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                    }
                    requests.anyRequest().authenticated();
                })
                .build();
    }
}
