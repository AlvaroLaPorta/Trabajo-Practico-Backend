package ar.edu.debates.gateway.filter;

import reactor.core.publisher.Mono;

@FunctionalInterface
public interface AccountStatusFallbackClient {
    Mono<String> fetchStatus(String sub);
}