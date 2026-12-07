package ar.edu.debates.debate.integration.osrm;

import ar.edu.debates.debate.feature.distance.port.out.RouteCalculationPort;
import ar.edu.debates.debate.shared.exception.DebateDependencyException;
import ar.edu.debates.debate.shared.exception.DebateDomainException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

@Component
public class OsrmRouteAdapter implements RouteCalculationPort {
    private final RestClient client;

    public OsrmRouteAdapter(RestClient.Builder builder,
            @Qualifier("serviceRequestFactory") SimpleClientHttpRequestFactory requestFactory,
            @Value("${debate.osrm.base-url:http://localhost:5000}") String baseUrl) {
        this.client = builder.clone().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    @Override
    public Route calculate(BigDecimal originLatitude, BigDecimal originLongitude,
                           BigDecimal destinationLatitude, BigDecimal destinationLongitude) {
        try {
            OsrmResponse response = client.get()
                    .uri("/route/v1/driving/{originLon},{originLat};{destinationLon},{destinationLat}?overview=false&steps=false",
                            coordinate(originLongitude), coordinate(originLatitude),
                            coordinate(destinationLongitude), coordinate(destinationLatitude))
                    .retrieve().body(OsrmResponse.class);
            if (response != null && "NoRoute".equals(response.code())) {
                throw new DebateDomainException("OSRM no encontro una ruta entre esas coordenadas");
            }
            if (response == null || !"Ok".equals(response.code())
                    || response.routes() == null || response.routes().isEmpty()
                    || response.routes().get(0).distance() == null
                    || response.routes().get(0).duration() == null
                    || !Double.isFinite(response.routes().get(0).distance())
                    || !Double.isFinite(response.routes().get(0).duration())
                    || response.routes().get(0).distance() < 0
                    || response.routes().get(0).duration() < 0) {
                throw new DebateDependencyException("OSRM devolvio una respuesta de ruta invalida", null);
            }
            var route = response.routes().get(0);
            return new Route(Math.round(route.distance()), formatDuration(route.duration()));
        } catch (DebateDomainException | DebateDependencyException exception) {
            throw exception;
        } catch (RestClientResponseException exception) {
            throw new DebateDependencyException("OSRM no pudo procesar la consulta", exception);
        } catch (RestClientException exception) {
            throw new DebateDependencyException("El servicio OSRM no esta disponible", exception);
        }
    }

    private static String coordinate(BigDecimal coordinate) {
        return coordinate.stripTrailingZeros().toPlainString();
    }

    private static String formatDuration(double seconds) {
        long minutes = Math.round(seconds / 60.0);
        if (minutes < 1) return Math.max(1, Math.round(seconds)) + " s";
        long hours = minutes / 60;
        long remainingMinutes = minutes % 60;
        if (hours == 0) return minutes + " min";
        if (remainingMinutes == 0) return hours + " h";
        return String.format(Locale.ROOT, "%d h %d min", hours, remainingMinutes);
    }

    private record OsrmResponse(String code, List<OsrmRoute> routes) { }
    private record OsrmRoute(Double distance, Double duration) { }
}
