package ar.edu.debates.debate.config;

import ar.edu.debates.common.security.KeycloakRoleConverter;
import ar.edu.debates.common.security.AccountStatusHeaderFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfiguration {
    private static org.springframework.security.authorization.AuthorizationManager<
            org.springframework.security.web.access.intercept.RequestAuthorizationContext> hasServiceClient(String... allowedClients) {
        java.util.Set<String> allowed = java.util.Set.of(allowedClients);
        return (authentication, context) -> {
            var auth = authentication.get();
            if (auth == null || !auth.isAuthenticated()) {
                return new org.springframework.security.authorization.AuthorizationDecision(false);
            }
            boolean isService = auth.getAuthorities().stream()
                    .anyMatch(a -> "ROLE_SERVICE".equals(a.getAuthority()));
            if (!isService) {
                return new org.springframework.security.authorization.AuthorizationDecision(false);
            }
            if (auth instanceof org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken jwtAuth) {
                String azp = jwtAuth.getToken().getClaimAsString("azp");
                return new org.springframework.security.authorization.AuthorizationDecision(
                        azp != null && allowed.contains(azp));
            }
            return new org.springframework.security.authorization.AuthorizationDecision(false);
        };
    }    
    @Bean
    SecurityFilterChain debateSecurityFilterChain(HttpSecurity http) throws Exception {
        JwtAuthenticationConverter jwtConverter = new JwtAuthenticationConverter();
        jwtConverter.setJwtGrantedAuthoritiesConverter(new KeycloakRoleConverter());

        return http
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.GET, "/v3/api-docs", "/v3/api-docs/**").permitAll()
                        .requestMatchers("/internal/**").access(hasServiceClient("user-service"))
                        .requestMatchers("/api/v1/mediators/curated", "/api/v1/mediators/curated/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET,
                                "/api/v1/debates", "/api/v1/debates/*",
                                "/api/v1/categories", "/api/v1/places", "/api/v1/mediators", "/api/v1/distance").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/categories").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/categories/*").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/places").hasRole("ADMIN")
                        .anyRequest().hasAnyRole("USER", "ADMIN"))
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtConverter)))
                .addFilterAfter(new AccountStatusHeaderFilter(), BearerTokenAuthenticationFilter.class)
                .build();
    }
}
