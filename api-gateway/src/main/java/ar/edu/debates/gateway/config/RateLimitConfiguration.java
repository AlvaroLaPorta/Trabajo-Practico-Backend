package ar.edu.debates.gateway.config;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import reactor.core.publisher.Mono;

@Configuration
public class RateLimitConfiguration {

    @Bean
    public KeyResolver clientKeyResolver() {
        return exchange -> exchange.getPrincipal()
            .ofType(Authentication.class)
            .filter(Authentication::isAuthenticated)
            .filter(authentication -> !(authentication instanceof AnonymousAuthenticationToken))
            .map(authentication -> "user:" + authentication.getName())
            .switchIfEmpty(Mono.fromSupplier(() -> exchange.getRequest().getRemoteAddress() == null
                ? "ip:unknown"
                : "ip:" + exchange.getRequest().getRemoteAddress().getAddress().getHostAddress()));
    }
}
