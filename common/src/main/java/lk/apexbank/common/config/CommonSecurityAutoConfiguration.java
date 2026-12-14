package lk.apexbank.common.config;

import java.util.ArrayList;
import java.util.List;
import lk.apexbank.common.security.ProblemAccessDeniedHandler;
import lk.apexbank.common.security.ProblemAuthenticationEntryPoint;
import lk.apexbank.common.security.ResourceServerSecurity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerAutoConfiguration;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.web.OAuth2ResourceServerWebSecurityAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

/** Resource-server defaults: JWT validators, authority mapping and a deny-by-default filter chain. */
@AutoConfiguration(before = {ServletWebSecurityAutoConfiguration.class, OAuth2ResourceServerAutoConfiguration.class,
        OAuth2ResourceServerWebSecurityAutoConfiguration.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableConfigurationProperties(ApexBankSecurityProperties.class)
public class CommonSecurityAutoConfiguration {

    // Spring Boot adds every OAuth2TokenValidator<Jwt> bean to its decoder, after signature checks.

    @Bean
    OAuth2TokenValidator<Jwt> apexBankIssuerValidator(ApexBankSecurityProperties properties) {
        return new JwtIssuerValidator(properties.issuer());
    }

    @Bean
    OAuth2TokenValidator<Jwt> apexBankAudienceValidator(ApexBankSecurityProperties properties) {
        return new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                audience -> audience != null && audience.contains(properties.audience()));
    }

    @Bean
    OAuth2TokenValidator<Jwt> apexBankExpiryRequiredValidator() {
        // The default timestamp validator accepts a token that has no exp claim at all.
        return new JwtClaimValidator<Object>(JwtClaimNames.EXP, expiry -> expiry != null);
    }

    @Bean
    OAuth2TokenValidator<Jwt> apexBankSubjectRequiredValidator() {
        return new JwtClaimValidator<String>(JwtClaimNames.SUB, subject -> subject != null && !subject.isBlank());
    }

    /** Maps {@code scope} to {@code SCOPE_*} and {@code roles} to {@code ROLE_*}. */
    @Bean
    @ConditionalOnMissingBean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter scopes = new JwtGrantedAuthoritiesConverter();
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            List<GrantedAuthority> authorities = new ArrayList<>(scopes.convert(jwt));
            authorities.addAll(roles.convert(jwt));
            return authorities;
        });
        return converter;
    }

    @Bean
    @ConditionalOnMissingBean
    ResourceServerSecurity resourceServerSecurity(JwtAuthenticationConverter jwtAuthenticationConverter) {
        return new ResourceServerSecurity(jwtAuthenticationConverter,
                new ProblemAuthenticationEntryPoint(), new ProblemAccessDeniedHandler());
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnMissingBean(SecurityFilterChain.class)
    @EnableWebSecurity
    static class DefaultChainConfiguration {

        @Bean
        SecurityFilterChain apexBankSecurityFilterChain(HttpSecurity http, ResourceServerSecurity security,
                @Value("${springdoc.api-docs.enabled:false}") boolean apiDocsEnabled) throws Exception {
            return security.apply(http)
                    .authorizeHttpRequests(requests -> {
                        requests.requestMatchers("/actuator/health", "/actuator/health/**").permitAll();
                        if (apiDocsEnabled) {
                            requests.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                        }
                        requests.anyRequest().authenticated();
                    })
                    .build();
        }
    }
}
