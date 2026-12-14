package lk.apexbank.notification.security;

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
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class NotificationSecurityConfig {

    static final String SEND_AUTHORITY = "SCOPE_notifications:send";

    @Bean
    SecurityFilterChain apiChain(HttpSecurity http, ResourceServerSecurity security,
            @Value("${springdoc.api-docs.enabled:false}") boolean apiDocsEnabled) throws Exception {
        return security.apply(http)
                .authorizeHttpRequests(requests -> {
                    requests.requestMatchers("/actuator/health", "/actuator/health/**").permitAll();
                    if (apiDocsEnabled) {
                        requests.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                    }
                    // A service token with the scope; a user token is refused whatever it claims.
                    requests.requestMatchers("/internal/**").access((authentication, context) ->
                            new AuthorizationDecision(maySend(authentication.get())));
                    requests.anyRequest().authenticated();
                })
                .build();
    }

    private static boolean maySend(Authentication authentication) {
        return authentication != null && Subjects.isService(authentication.getName())
                && authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                        .anyMatch(SEND_AUTHORITY::equals);
    }
}
