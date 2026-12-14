package lk.apexbank.gateway.security;

import java.util.List;
import lk.apexbank.gateway.config.GatewayProperties;
import lk.apexbank.gateway.error.ErrorCode;
import lk.apexbank.gateway.error.ProblemWriter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.server.resource.web.server.authentication.ServerBearerTokenAuthenticationConverter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.authentication.ServerAuthenticationConverter;
import org.springframework.security.web.server.firewall.ServerExchangeRejectedHandler;
import org.springframework.security.web.server.util.matcher.OrServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
import reactor.core.publisher.Mono;

@Configuration(proxyBeanMethods = false)
@EnableWebFluxSecurity
public class GatewaySecurityConfig {

    /** The same three endpoints identity-service leaves open, plus the gateway's own health. */
    private static final ServerWebExchangeMatcher PUBLIC_ENDPOINTS = new OrServerWebExchangeMatcher(
            ServerWebExchangeMatchers.pathMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login"),
            ServerWebExchangeMatchers.pathMatchers(HttpMethod.GET, "/.well-known/jwks.json", "/actuator/health",
                    "/actuator/health/**"));

    @Bean
    SecurityWebFilterChain gatewayChain(ServerHttpSecurity http, ReactiveJwtDecoder decoder) {
        ProblemEntryPoint entryPoint = new ProblemEntryPoint();
        ProblemAccessDeniedHandler accessDenied = new ProblemAccessDeniedHandler();
        return http
                // CSRF is disabled: the API is stateless and authenticated by a bearer token that a
                // browser never attaches by itself, so there is no ambient credential to abuse.
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDenied))
                .oauth2ResourceServer(server -> server
                        .bearerTokenConverter(bearerTokens())
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDenied)
                        .jwt(jwt -> jwt.jwtDecoder(decoder)))
                .authorizeExchange(exchanges -> exchanges
                        .matchers(PUBLIC_ENDPOINTS).permitAll()
                        .anyExchange().authenticated())
                .build();
    }

    /** Public endpoints ignore the Authorization header: a stale token cannot break a login. */
    private static ServerAuthenticationConverter bearerTokens() {
        ServerBearerTokenAuthenticationConverter bearer = new ServerBearerTokenAuthenticationConverter();
        return exchange -> PUBLIC_ENDPOINTS.matches(exchange)
                .flatMap(match -> match.isMatch() ? Mono.empty() : bearer.convert(exchange));
    }

    /** Nor do they pass it on. */
    @Bean
    org.springframework.web.server.WebFilter dropAuthorizationOnPublicEndpoints() {
        return (exchange, chain) -> PUBLIC_ENDPOINTS.matches(exchange).flatMap(match -> chain.filter(match.isMatch()
                ? exchange.mutate()
                        .request(request -> request.headers(h -> h.remove(HttpHeaders.AUTHORIZATION)))
                        .build()
                : exchange));
    }

    /** Verifies with identity-service's public keys. Only user tokens are valid at the gateway. */
    @Bean
    ReactiveJwtDecoder jwtDecoder(GatewayProperties properties) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withJwkSetUri(properties.jwksUri())
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(validator(properties));
        return decoder;
    }

    static OAuth2TokenValidator<Jwt> validator(GatewayProperties properties) {
        return new DelegatingOAuth2TokenValidator<>(List.of(
                new JwtTimestampValidator(),
                new JwtIssuerValidator(properties.issuer()),
                new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                        audience -> audience != null && audience.contains(properties.audience())),
                new JwtClaimValidator<Object>(JwtClaimNames.EXP, expiry -> expiry != null),
                // Service tokens are for internal calls, which never pass through the gateway.
                new JwtClaimValidator<String>(JwtClaimNames.SUB,
                        subject -> subject != null && !subject.isBlank() && !subject.startsWith("svc:"))));
    }

    /** Requests the firewall refuses (encoded slashes, traversal) get Problem Details too. */
    @Bean
    ServerExchangeRejectedHandler rejectedRequestHandler() {
        return (exchange, rejected) ->
                ProblemWriter.write(exchange, ErrorCode.VALIDATION_FAILED, "Invalid request");
    }
}
