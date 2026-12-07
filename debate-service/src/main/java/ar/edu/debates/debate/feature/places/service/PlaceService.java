package ar.edu.debates.debate.feature.places.service;

import ar.edu.debates.debate.feature.places.port.out.GooglePlacesPort;
import ar.edu.debates.debate.shared.exception.DebateConflictException;
import ar.edu.debates.debate.shared.exception.DebateDomainException;

import ar.edu.debates.debate.feature.places.domain.Place;
import ar.edu.debates.debate.feature.places.dto.PlaceResponse;
import ar.edu.debates.debate.feature.places.repository.PlaceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;

@Service
public class PlaceService {
    private final PlaceRepository places;
    private final GooglePlacesPort googlePlaces;

    public PlaceService(PlaceRepository places, GooglePlacesPort googlePlaces) {
        this.places = places;
        this.googlePlaces = googlePlaces;
    }

    @Transactional
    public PlaceResponse authorize(String googlePlaceId) {
        String id = googlePlaceId == null ? "" : googlePlaceId.trim();
        if (!id.matches("[A-Za-z0-9_-]{1,200}")) {
            throw new DebateDomainException("El identificador de Google Places es inválido");
        }
        if (places.existsByGooglePlaceId(id)) {
            throw new DebateConflictException("El lugar ya está registrado");
        }
        var details = googlePlaces.getPlace(id);
        Place place = places.saveAndFlush(Place.googlePlace(id));
        return response(place, details);
    }

    @Transactional(readOnly = true)
    public List<PlaceResponse> listAuthorized() {
        return places.findAllByActiveTrueOrderByNameAsc().stream()
                .map(this::details)
                .sorted(Comparator.comparing(PlaceResponse::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public PlaceResponse details(Place place) {
        if (place.isGoogleBacked()) {
            return response(place, googlePlaces.getPlace(place.getGooglePlaceId()));
        }
        return new PlaceResponse(place.getId(), place.getGooglePlaceId(), place.getName(),
                place.getAddress(), place.getLatitude(), place.getLongitude(), "LOCAL", List.of());
    }

    private static PlaceResponse response(Place place, GooglePlacesPort.PlaceDetails details) {
        return new PlaceResponse(place.getId(), details.googlePlaceId(), details.name(), details.address(),
                details.latitude(), details.longitude(), "GOOGLE_MAPS", details.attributions().stream()
                .map(attribution -> new PlaceResponse.Attribution(
                        attribution.provider(), attribution.providerUri())).toList());
    }
}
