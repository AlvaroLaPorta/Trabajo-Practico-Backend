package ar.edu.debates.debate.feature.places.port.out;

import java.math.BigDecimal;
import java.util.List;

public interface GooglePlacesPort {
    PlaceDetails getPlace(String googlePlaceId);

    record PlaceDetails(String googlePlaceId, String name, String address,
                        BigDecimal latitude, BigDecimal longitude, List<Attribution> attributions) { }
    record Attribution(String provider, String providerUri) { }
}
