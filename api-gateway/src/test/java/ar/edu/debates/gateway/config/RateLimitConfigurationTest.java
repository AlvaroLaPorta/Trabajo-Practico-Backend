package ar.edu.debates.gateway.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.server.context.SecurityContextServerWebExchange;

import java.net.InetSocketAddress;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RateLimitConfigurationTest {
    private final RateLimitConfiguration configuration = new RateLimitConfiguration();

    @Test
    void authenticatedRequestsUseTheUserSubjectAsTheRateLimitKey() {
        var exchange = exchange();
        var authentication = UsernamePasswordAuthenticationToken.authenticated(
                "alice-sub", "token", List.of(new SimpleGrantedAuthority("ROLE_USER")));
        var authenticatedExchange = new SecurityContextServerWebExchange(
                exchange, reactor.core.publisher.Mono.just(new SecurityContextImpl(authentication)));

        String key = configuration.clientKeyResolver().resolve(authenticatedExchange).block();

        assertEquals("user:alice-sub", key);
    }

    @Test
    void anonymousRequestsUseTheirRemoteIpAsTheRateLimitKey() {
        var exchange = exchange();
        var anonymous = new AnonymousAuthenticationToken("test", "anonymousUser",
                List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS")));
        var anonymousExchange = new SecurityContextServerWebExchange(
                exchange, reactor.core.publisher.Mono.just(new SecurityContextImpl(anonymous)));

        String key = configuration.clientKeyResolver().resolve(anonymousExchange).block();

        assertEquals("ip:192.0.2.10", key);
    }

    @Test
    void anonymousRequestsWithoutRemoteAddressFallbackToUnknownIpKey() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/debates").build());
        var anonymous = new AnonymousAuthenticationToken("test", "anonymousUser",
                List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS")));
        var anonymousExchange = new SecurityContextServerWebExchange(
                exchange, reactor.core.publisher.Mono.just(new SecurityContextImpl(anonymous)));

        String key = configuration.clientKeyResolver().resolve(anonymousExchange).block();

        assertEquals("ip:unknown", key);
    }

    private static MockServerWebExchange exchange() {
        return MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/debates")
                .remoteAddress(new InetSocketAddress("192.0.2.10", 12345))
                .build());
    }
}
