package ar.edu.debates.debate.feature.places.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record PlaceResponse(UUID id, String googlePlaceId, String name, String address,
                            BigDecimal latitude, BigDecimal longitude, String source,
                            List<Attribution> attributions) {
    public record Attribution(String provider, String providerUri) { }
}
