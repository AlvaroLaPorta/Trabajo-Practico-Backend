package ar.edu.debates.debate.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.endpoint.RestClientClientCredentialsTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.ResourceAccessException;

import java.time.Duration;

@Configuration
public class UserServiceOAuthConfiguration {
    @Bean
    OAuth2AuthorizedClientManager debateServiceAuthorizedClientManager(
            ClientRegistrationRepository registrations,
            OAuth2AuthorizedClientService authorizedClients,
            @Qualifier("serviceRequestFactory") SimpleClientHttpRequestFactory requestFactory) {
        var tokenClient = new RestClientClientCredentialsTokenResponseClient();
        tokenClient.setRestClient(RestClient.builder()
                .requestFactory(requestFactory)
                .messageConverters(converters -> {
                    converters.clear();
                    converters.add(new FormHttpMessageConverter());
                    converters.add(new OAuth2AccessTokenResponseHttpMessageConverter());
                })
                .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler())
                .build());
        var manager = new AuthorizedClientServiceOAuth2AuthorizedClientManager(
                registrations, authorizedClients);
        manager.setAuthorizedClientProvider(
                OAuth2AuthorizedClientProviderBuilder.builder()
                        .clientCredentials(configurer -> configurer.accessTokenResponseClient(tokenClient))
                        .build());
        return manager;
    }

    @Bean
    SimpleClientHttpRequestFactory serviceRequestFactory(
            @Value("${debate.http.connect-timeout:2s}") Duration connectTimeout,
            @Value("${debate.http.read-timeout:5s}") Duration readTimeout) {
        if (connectTimeout.isZero() || connectTimeout.isNegative()
                || readTimeout.isZero() || readTimeout.isNegative()
                || connectTimeout.toMillis() < 1 || readTimeout.toMillis() < 1
                || connectTimeout.toMillis() > Integer.MAX_VALUE
                || readTimeout.toMillis() > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Los tiempos HTTP deben estar entre 1 ms y 2147483647 ms");
        }
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return factory;
    }

    @Bean
    RestClient userServiceRestClient(
            RestClient.Builder builder,
            @Qualifier("serviceBearerTokenInterceptor") ClientHttpRequestInterceptor tokenInterceptor,
            @Qualifier("correlationIdClientHttpRequestInterceptor") ClientHttpRequestInterceptor correlationIdInterceptor,
            @Qualifier("serviceRequestFactory") SimpleClientHttpRequestFactory requestFactory,
            @Value("${debate.user-service.base-url}") String baseUrl) {
        return builder
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .requestInterceptor(correlationIdInterceptor)
                .requestInterceptor(tokenInterceptor)
                .build();
    }

    @Bean
    @Qualifier("serviceBearerTokenInterceptor")
    ClientHttpRequestInterceptor serviceBearerTokenInterceptor(
            OAuth2AuthorizedClientManager authorizedClientManager) {
        return (request, body, execution) -> {
            var authorizeRequest = org.springframework.security.oauth2.client.OAuth2AuthorizeRequest
                    .withClientRegistrationId("user-service")
                    .principal("debate-service")
                    .build();
            org.springframework.security.oauth2.client.OAuth2AuthorizedClient authorizedClient;
            try {
                authorizedClient = authorizedClientManager.authorize(authorizeRequest);
            } catch (OAuth2AuthorizationException exception) {
                throw new ResourceAccessException("No se pudo obtener el token OAuth2 de servicio",
                        new java.io.IOException("Error al autenticar el servicio", exception));
            }
            if (authorizedClient == null) {
                throw new ResourceAccessException(
                        "No se pudo obtener el token OAuth2 de servicio");
            }
            request.getHeaders().setBearerAuth(authorizedClient.getAccessToken().getTokenValue());
            return execution.execute(request, body);
        };
    }

    @Bean
    @org.springframework.beans.factory.annotation.Qualifier("votingServiceRestClient")
    RestClient votingServiceRestClient(
            RestClient.Builder builder,
            @Qualifier("serviceBearerTokenInterceptor") ClientHttpRequestInterceptor tokenInterceptor,
            @Qualifier("correlationIdClientHttpRequestInterceptor") ClientHttpRequestInterceptor correlationIdInterceptor,
            @Qualifier("serviceRequestFactory") SimpleClientHttpRequestFactory requestFactory,
            @Value("${debate.voting-service.base-url}") String baseUrl) {
        return builder.baseUrl(baseUrl).requestFactory(requestFactory)
                .requestInterceptor(correlationIdInterceptor).requestInterceptor(tokenInterceptor).build();
    }
}
