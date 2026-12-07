package ar.edu.debates.gateway.filter;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class AccountStatusGlobalFilterTest {
    private final ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ReactiveValueOperations<String, String> valueOps = mock(ReactiveValueOperations.class);
    private final AccountStatusFallbackClient fallbackClient = mock(AccountStatusFallbackClient.class);
    private final AccountStatusGlobalFilter filter = new AccountStatusGlobalFilter(redis, fallbackClient);

    {
        when(redis.opsForValue()).thenReturn(valueOps);
    }

    @Test
    void anonymousRequestsAreForwardedWithoutTouchingRedisOrFallback() {
        ServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/debates/1");
        AtomicReference<ServerWebExchange> seenByChain = new AtomicReference<>();

        filter.filter(exchange, chain(seenByChain))
                .contextWrite(ReactiveSecurityContextHolder.withAuthentication(
                        new AnonymousAuthenticationToken("key", "anonymous",
                                List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS")))))
                .block();

        assertNotNull(seenByChain.get());
        verify(valueOps, never()).get(anyString());
        verifyNoInteractions(fallbackClient);
    }

    @Test
    void activeAccountInRedisIsForwardedWithoutCallingFallback() {
        when(valueOps.get("user:status:sub-active")).thenReturn(Mono.just("ACTIVE"));
        ServerWebExchange exchange = exchange(HttpMethod.POST, "/api/v1/debates");
        AtomicReference<ServerWebExchange> seenByChain = new AtomicReference<>();

        runAuthenticated(exchange, seenByChain, "sub-active");

        assertEquals("ACTIVE", seenByChain.get().getRequest().getHeaders().getFirst(AccountStatusGlobalFilter.HEADER));
        verifyNoInteractions(fallbackClient);
    }

    @Test
    void cacheMissQueriesFallbackAndForwardsActiveStatus() {
        when(valueOps.get("user:status:sub-miss-active")).thenReturn(Mono.empty());
        when(fallbackClient.fetchStatus("sub-miss-active")).thenReturn(Mono.just("active"));
        ServerWebExchange exchange = exchange(HttpMethod.POST, "/api/v1/debates");
        AtomicReference<ServerWebExchange> seenByChain = new AtomicReference<>();

        runAuthenticated(exchange, seenByChain, "sub-miss-active");

        assertEquals("ACTIVE", seenByChain.get().getRequest().getHeaders().getFirst(AccountStatusGlobalFilter.HEADER));
        verify(fallbackClient).fetchStatus("sub-miss-active");
    }

    @Test
    void cacheMissRejectsWithForbiddenWhenFallbackReportsBanned() {
        when(valueOps.get("user:status:sub-miss-banned")).thenReturn(Mono.empty());
        when(fallbackClient.fetchStatus("sub-miss-banned")).thenReturn(Mono.just("BANNED"));
        ServerWebExchange exchange = exchange(HttpMethod.POST, "/api/v1/debates");
        AtomicReference<ServerWebExchange> seenByChain = new AtomicReference<>();

        runAuthenticated(exchange, seenByChain, "sub-miss-banned");

        assertNull(seenByChain.get());
        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
        verify(fallbackClient).fetchStatus("sub-miss-banned");
    }

    @Test
    void cacheMissForwardsSuspendedHeaderWhenFallbackReportsSuspended() {
        when(valueOps.get("user:status:sub-miss-suspended")).thenReturn(Mono.empty());
        when(fallbackClient.fetchStatus("sub-miss-suspended")).thenReturn(Mono.just("SUSPENDED"));
        ServerWebExchange exchange = exchange(HttpMethod.POST, "/api/v1/votes");
        AtomicReference<ServerWebExchange> seenByChain = new AtomicReference<>();

        runAuthenticated(exchange, seenByChain, "sub-miss-suspended");

        assertEquals("SUSPENDED", seenByChain.get().getRequest().getHeaders().getFirst(AccountStatusGlobalFilter.HEADER));
        verify(fallbackClient).fetchStatus("sub-miss-suspended");
    }

    @Test
    void cacheMissFailsOpenAsSuspendedOnReadOnlyWhenFallbackFails() {
        when(valueOps.get("user:status:sub-miss-err")).thenReturn(Mono.empty());
        when(fallbackClient.fetchStatus("sub-miss-err")).thenReturn(Mono.error(new RuntimeException("user-service timeout")));
        ServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/debates/1");
        AtomicReference<ServerWebExchange> seenByChain = new AtomicReference<>();

        runAuthenticated(exchange, seenByChain, "sub-miss-err");

        assertEquals("SUSPENDED", seenByChain.get().getRequest().getHeaders().getFirst(AccountStatusGlobalFilter.HEADER));
    }

    @Test
    void cacheMissFailsClosedWith503OnMutationWhenFallbackFails() {
        when(valueOps.get("user:status:sub-miss-err")).thenReturn(Mono.empty());
        when(fallbackClient.fetchStatus("sub-miss-err")).thenReturn(Mono.error(new RuntimeException("user-service timeout")));
        ServerWebExchange exchange = exchange(HttpMethod.POST, "/api/v1/debates");
        AtomicReference<ServerWebExchange> seenByChain = new AtomicReference<>();

        ResponseStatusException thrown = assertThrows(ResponseStatusException.class,
                () -> runAuthenticated(exchange, seenByChain, "sub-miss-err"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, thrown.getStatusCode());
        assertNull(seenByChain.get());
    }

    @Test
    void bannedAccountIsRejectedWithForbiddenAndNeverReachesTheChain() {
        when(valueOps.get("user:status:sub-banned")).thenReturn(Mono.just("BANNED"));
        ServerWebExchange exchange = exchange(HttpMethod.POST, "/api/v1/debates");
        AtomicReference<ServerWebExchange> seenByChain = new AtomicReference<>();

        runAuthenticated(exchange, seenByChain, "sub-banned");

        assertNull(seenByChain.get());
        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
        verifyNoInteractions(fallbackClient);
    }

    @Test
    void suspendedAccountIsForwardedWithTheStatusHeaderSetSoTheServiceDecides() {
        when(valueOps.get("user:status:sub-suspended")).thenReturn(Mono.just("suspended"));
        ServerWebExchange exchange = exchange(HttpMethod.POST, "/api/v1/votes");
        AtomicReference<ServerWebExchange> seenByChain = new AtomicReference<>();

        runAuthenticated(exchange, seenByChain, "sub-suspended");

        assertEquals("SUSPENDED", seenByChain.get().getRequest().getHeaders().getFirst(AccountStatusGlobalFilter.HEADER));
        verifyNoInteractions(fallbackClient);
    }

    @Test
    void failsOpenAsSuspendedWhenRedisIsDownAndTheRequestIsReadOnly() {
        when(valueOps.get("user:status:sub-x")).thenReturn(Mono.error(new RedisConnectionFailureException("down")));
        ServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/debates/1");
        AtomicReference<ServerWebExchange> seenByChain = new AtomicReference<>();

        runAuthenticated(exchange, seenByChain, "sub-x");

        assertEquals("SUSPENDED", seenByChain.get().getRequest().getHeaders().getFirst(AccountStatusGlobalFilter.HEADER));
        verifyNoInteractions(fallbackClient);
    }

    @Test
    void failsClosedWith503WhenRedisIsDownAndTheRequestWouldChangeState() {
        when(valueOps.get("user:status:sub-x")).thenReturn(Mono.error(new RedisConnectionFailureException("down")));
        ServerWebExchange exchange = exchange(HttpMethod.POST, "/api/v1/debates");
        AtomicReference<ServerWebExchange> seenByChain = new AtomicReference<>();

        ResponseStatusException thrown = assertThrows(ResponseStatusException.class,
                () -> runAuthenticated(exchange, seenByChain, "sub-x"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, thrown.getStatusCode());
        assertNull(seenByChain.get());
        verifyNoInteractions(fallbackClient);
    }

    private void runAuthenticated(ServerWebExchange exchange, AtomicReference<ServerWebExchange> seenByChain, String sub) {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("sub", sub)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .build();
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_USER"));
        JwtAuthenticationToken auth = new JwtAuthenticationToken(jwt, authorities);

        filter.filter(exchange, chain(seenByChain))
                .contextWrite(ReactiveSecurityContextHolder.withAuthentication(auth))
                .block();
    }

    private static ServerWebExchange exchange(HttpMethod method, String path) {
        MockServerHttpRequest request = MockServerHttpRequest.method(method, path).build();
        return MockServerWebExchange.from(request);
    }

    private static org.springframework.cloud.gateway.filter.GatewayFilterChain chain(AtomicReference<ServerWebExchange> seenByChain) {
        return exch -> {
            seenByChain.set(exch);
            return Mono.empty();
        };
    }
}