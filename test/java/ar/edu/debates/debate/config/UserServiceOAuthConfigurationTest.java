package ar.edu.debates.debate.config;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class UserServiceOAuthConfigurationTest {
    private final UserServiceOAuthConfiguration configuration = new UserServiceOAuthConfiguration();

    @Test
    void serviceRequestUsesConfiguredReadTimeout() throws Exception {
        HttpServer server = server();
        server.createContext("/slow", exchange -> {
            try { Thread.sleep(600); } catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
            try { exchange.sendResponseHeaders(200, -1); } finally { exchange.close(); }
        });
        server.start();
        try {
            var factory = configuration.serviceRequestFactory(Duration.ofSeconds(1), Duration.ofMillis(100));
            var client = configuration.userServiceRestClient(RestClient.builder(),
                    (request, body, execution) -> execution.execute(request, body),
                    (request, body, execution) -> execution.execute(request, body), factory, baseUrl(server));
            assertThrows(ResourceAccessException.class, () -> client.get().uri("/slow").retrieve().toBodilessEntity());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void tokenClientCanParseOAuthResponseAndUsesConfiguredTimeout() throws Exception {
        HttpServer server = server();
        server.createContext("/token", exchange -> {
            byte[] response = "{\"access_token\":\"service-token\",\"token_type\":\"Bearer\",\"expires_in\":300}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (var output = exchange.getResponseBody()) { output.write(response); }
        });
        server.createContext("/slow-token", exchange -> {
            try { Thread.sleep(600); } catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
            try { exchange.sendResponseHeaders(200, -1); } finally { exchange.close(); }
        });
        server.start();
        try {
            var factory = configuration.serviceRequestFactory(Duration.ofSeconds(1), Duration.ofSeconds(3));
            var registration = registration(baseUrl(server) + "/token");
            var registrations = new InMemoryClientRegistrationRepository(registration);
            var manager = configuration.debateServiceAuthorizedClientManager(registrations,
                    new InMemoryOAuth2AuthorizedClientService(registrations), factory);
            var request = OAuth2AuthorizeRequest.withClientRegistrationId("user-service").principal("test").build();
            assertEquals("service-token", manager.authorize(request).getAccessToken().getTokenValue());

            var slowRegistrations = new InMemoryClientRegistrationRepository(registration(baseUrl(server) + "/slow-token"));
            var slowFactory = configuration.serviceRequestFactory(Duration.ofSeconds(1), Duration.ofMillis(100));
            var slowManager = configuration.debateServiceAuthorizedClientManager(slowRegistrations,
                    new InMemoryOAuth2AuthorizedClientService(slowRegistrations), slowFactory);
            assertThrows(OAuth2AuthorizationException.class, () -> slowManager.authorize(request));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void refusesInfiniteOrInvalidTimeouts() {
        assertThrows(IllegalArgumentException.class,
                () -> configuration.serviceRequestFactory(Duration.ZERO, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class,
                () -> configuration.serviceRequestFactory(Duration.ofSeconds(1), Duration.ofNanos(1)));
    }

    private static ClientRegistration registration(String tokenUri) {
        return ClientRegistration.withRegistrationId("user-service")
                .clientId("client").clientSecret("secret")
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .tokenUri(tokenUri).build();
    }

    private static HttpServer server() throws Exception {
        return HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    }

    private static String baseUrl(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }
}
