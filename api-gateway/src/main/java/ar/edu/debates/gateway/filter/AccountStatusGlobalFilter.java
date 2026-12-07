package ar.edu.debates.gateway.filter;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.Locale;
import java.util.Optional;

@Component
public class AccountStatusGlobalFilter implements GlobalFilter, Ordered {

    public static final String HEADER = "X-Account-Status";
    private static final String KEY_PREFIX = "user:status:";

    private final ReactiveStringRedisTemplate redis;
    private final AccountStatusFallbackClient fallbackClient;

    public AccountStatusGlobalFilter(ReactiveStringRedisTemplate redis,
                                     AccountStatusFallbackClient fallbackClient) {
        this.redis = redis;
        this.fallbackClient = fallbackClient;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return ReactiveSecurityContextHolder.getContext()
                .flatMap(ctx -> Mono.justOrEmpty(ctx.getAuthentication()))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(auth -> {
                    if (auth.isEmpty() || !(auth.get() instanceof JwtAuthenticationToken jwtAuth)) {
                        return chain.filter(exchange);
                    }
                    String sub = jwtAuth.getToken().getSubject();
                    boolean readOnly = isReadOnly(exchange.getRequest().getMethod());

                    return redis.opsForValue().get(KEY_PREFIX + sub)
                            .switchIfEmpty(Mono.defer(() -> fallbackClient.fetchStatus(sub)))
                            .map(v -> v.trim().toUpperCase(Locale.ROOT))
                            .onErrorResume(e -> readOnly
                                    ? Mono.just("SUSPENDED")
                                    : Mono.error(new ResponseStatusException(
                                            HttpStatus.SERVICE_UNAVAILABLE,
                                            "No se pudo verificar el estado de la cuenta")))
                            .flatMap(status -> {
                                if ("BANNED".equals(status)) {
                                    exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN);
                                    return exchange.getResponse().setComplete();
                                }
                                ServerWebExchange mutated = exchange.mutate()
                                        .request(r -> r.headers(h -> h.set(HEADER, status)))
                                        .build();
                                return chain.filter(mutated);
                            });
                });
    }

    private static boolean isReadOnly(HttpMethod method) {
        return HttpMethod.GET.equals(method) || HttpMethod.HEAD.equals(method)
                || HttpMethod.OPTIONS.equals(method);
    }

    @Override
    public int getOrder() {
        return 10;
    }
}