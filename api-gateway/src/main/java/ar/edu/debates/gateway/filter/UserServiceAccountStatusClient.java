package ar.edu.debates.gateway.filter;

import io.netty.channel.ChannelOption;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.security.oauth2.client.AuthorizedClientServiceReactiveOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.InMemoryReactiveOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.reactive.function.client.ServerOAuth2AuthorizedClientExchangeFilterFunction;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;

import java.time.Duration;

@Component
public class UserServiceAccountStatusClient implements AccountStatusFallbackClient {

    private static final Duration TIMEOUT = Duration.ofSeconds(2);
    private final WebClient webClient;

    public UserServiceAccountStatusClient(
            ReactiveClientRegistrationRepository clientRegistrations,
            @Value("${USER_SERVICE_URL:http://user-service:8081}") String userServiceUrl) {

        var clientService = new InMemoryReactiveOAuth2AuthorizedClientService(clientRegistrations);
        var authorizedClientManager = new AuthorizedClientServiceReactiveOAuth2AuthorizedClientManager(
                clientRegistrations, clientService);

        var oauth2Filter = new ServerOAuth2AuthorizedClientExchangeFilterFunction(authorizedClientManager);
        oauth2Filter.setDefaultClientRegistrationId("user-service");

        HttpClient httpClient = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 1500)
                .responseTimeout(TIMEOUT);

        this.webClient = WebClient.builder()
                .baseUrl(userServiceUrl)
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .filter(oauth2Filter)
                .build();
    }

    @Override
    public Mono<String> fetchStatus(String sub) {
        return webClient.get()
                .uri("/internal/users/{sub}/status", sub)
                .retrieve()
                .bodyToMono(AccountStatusResponse.class)
                .mapNotNull(AccountStatusResponse::status)
                .filter(status -> !status.isBlank())
                .switchIfEmpty(Mono.error(new IllegalStateException("Respuesta vacía de user-service")))
                .timeout(TIMEOUT);
    }

    private record AccountStatusResponse(String status) { }
}