package ar.edu.debates.debate.integration.googlemaps;

import ar.edu.debates.debate.feature.places.port.out.GooglePlacesPort;
import ar.edu.debates.debate.shared.exception.DebateDependencyException;
import ar.edu.debates.debate.shared.exception.DebateDomainException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;

@Component
public class GooglePlacesAdapter implements GooglePlacesPort {
    private static final String PLACE_FIELD_MASK = "id,displayName,formattedAddress,location,attributions";
    private final RestClient placesClient;
    private final String apiKey;
    @Autowired
    public GooglePlacesAdapter(RestClient.Builder builder,
            @Qualifier("serviceRequestFactory") SimpleClientHttpRequestFactory requestFactory,
            @Value("${debate.google-places.base-url:https://places.googleapis.com}") String placesBaseUrl,
            @Value("${debate.google-places.api-key:}") String apiKey) {
        this.placesClient = builder.clone().baseUrl(placesBaseUrl)
                .requestFactory(requestFactory).build();
        this.apiKey = apiKey;
    }

    GooglePlacesAdapter(RestClient placesClient, String apiKey) {
        this.placesClient = placesClient;
        this.apiKey = apiKey;
    }

    @Override
    public PlaceDetails getPlace(String googlePlaceId) {
        requireApiKey();
        try {
            GooglePlace result = placesClient.get()
                    .uri(uri -> uri.pathSegment("v1", "places", googlePlaceId)
                            .queryParam("languageCode", "es").build())
                    .header("X-Goog-Api-Key", apiKey)
                    .header("X-Goog-FieldMask", PLACE_FIELD_MASK)
                    .retrieve().body(GooglePlace.class);
            if (result == null || !googlePlaceId.equals(result.id()) || result.displayName() == null
                    || blank(result.displayName().text()) || blank(result.formattedAddress())
                    || result.location() == null || result.location().latitude() == null
                    || result.location().longitude() == null
                    || result.location().latitude().abs().compareTo(BigDecimal.valueOf(90)) > 0
                    || result.location().longitude().abs().compareTo(BigDecimal.valueOf(180)) > 0) {
                throw new DebateDependencyException("Google Places devolvio un lugar incompleto", null);
            }
            return new PlaceDetails(result.id(), result.displayName().text(), result.formattedAddress(),
                    result.location().latitude(), result.location().longitude(),
                    result.attributions() == null ? List.of() : result.attributions().stream()
                            .map(attribution -> new Attribution(attribution.provider(), attribution.providerUri()))
                            .toList());
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode() == HttpStatus.NOT_FOUND) {
                throw new DebateDomainException("El lugar no existe en Google Places");
            }
            throw new DebateDependencyException("Google Places no pudo procesar la consulta", exception);
        } catch (RestClientException exception) {
            throw new DebateDependencyException("Google Places no esta disponible", exception);
        }
    }

    private void requireApiKey() {
        if (apiKey == null || apiKey.isBlank()) {
            throw new DebateDependencyException("Google Places no esta configurado", null);
        }
    }

    private static boolean blank(String value) { return value == null || value.isBlank(); }

    private record GooglePlace(String id, DisplayName displayName, String formattedAddress,
                               LocationValue location, List<ProviderAttribution> attributions) { }
    private record ProviderAttribution(String provider, String providerUri) { }
    private record DisplayName(String text) { }
    private record LocationValue(BigDecimal latitude, BigDecimal longitude) { }
}
