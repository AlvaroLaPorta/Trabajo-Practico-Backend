package ar.edu.debates.debate.feature.places.repository;

import ar.edu.debates.debate.feature.places.domain.Place;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface PlaceRepository extends JpaRepository<Place, UUID> {
    boolean existsByGooglePlaceId(String googlePlaceId);

    java.util.List<Place> findAllByActiveTrueOrderByNameAsc();
}
