package io.c4us.masterbackend.saas.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

import java.util.List;

/**
 * Chaîne dédiée à l'API SaaS authentifiée (/api/saas/**), prioritaire sur la chaîne historique.
 * Les endpoints publics (formulaires, logos) sont sous /api/public/** et restent ouverts.
 */
@Configuration
public class SaasSecurityConfig {

    @Bean
    @Order(1)
    public SecurityFilterChain saasFilterChain(HttpSecurity http) throws Exception {
        http
            .securityMatcher("/api/saas/**")
            .csrf(csrf -> csrf.disable())
            .cors(Customizer.withDefaults())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                .requestMatchers("/api/saas/auth/**").permitAll()
                .requestMatchers("/api/saas/plateforme/**").hasRole("SUPER_ADMIN")
                .requestMatchers("/api/saas/org/**").hasRole("ORG_ADMIN")
                .anyRequest().authenticated())
            .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(converter())));
        return http.build();
    }

    private JwtAuthenticationConverter converter() {
        JwtAuthenticationConverter c = new JwtAuthenticationConverter();
        c.setJwtGrantedAuthoritiesConverter(jwt -> {
            String role = jwt.getClaimAsString(JwtService.CLAIM_ROLE);
            return role == null ? List.of() : List.of(new SimpleGrantedAuthority("ROLE_" + role));
        });
        return c;
    }
}
