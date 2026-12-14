package lk.apexbank.payment.security;

import lk.apexbank.common.security.ResourceServerSecurity;
import lk.apexbank.common.security.Subjects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class PaymentSecurityConfig {

    static final String DISBURSE_AUTHORITY = "SCOPE_payments:disburse";

    @Bean
    SecurityFilterChain apiChain(HttpSecurity http, ResourceServerSecurity security,
            @Value("${springdoc.api-docs.enabled:false}") boolean apiDocsEnabled) throws Exception {
        return security.apply(http)
                .authorizeHttpRequests(requests -> {
                    requests.requestMatchers("/actuator/health", "/actuator/health/**").permitAll();
                    if (apiDocsEnabled) {
                        requests.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                    }
                    requests.requestMatchers("/internal/v1/disbursements").access((authentication, context) ->
                            new AuthorizationDecision(mayDisburse(authentication.get())));
                    requests.requestMatchers("/internal/**").denyAll();
                    requests.anyRequest().authenticated();
                })
                .build();
    }

    /**
     * A service token needs the scope. A user token must not carry it: identity never issues one that
     * does. Which customer a user may disburse to is checked against the body, in the controller.
     */
    private static boolean mayDisburse(Authentication authentication) {
        if (!(authentication instanceof JwtAuthenticationToken)) {
            return false;
        }
        boolean service = Subjects.isService(authentication.getName());
        boolean scoped = authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .anyMatch(DISBURSE_AUTHORITY::equals);
        return service == scoped;
    }
}
