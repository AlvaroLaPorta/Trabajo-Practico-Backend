package ar.edu.debates.debate.feature.distance.port.out;

import java.math.BigDecimal;

public interface RouteCalculationPort {
    Route calculate(BigDecimal originLatitude, BigDecimal originLongitude,
                    BigDecimal destinationLatitude, BigDecimal destinationLongitude);

    record Route(long distanceMeters, String durationText) { }
}
