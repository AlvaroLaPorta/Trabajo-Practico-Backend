package ar.edu.debates.debate.feature.distance.service;

import ar.edu.debates.debate.feature.distance.port.out.RouteCalculationPort;
import ar.edu.debates.debate.feature.distance.dto.DistanceResponse;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Service
public class DistanceService {
    private final RouteCalculationPort routeCalculation;

    public DistanceService(RouteCalculationPort routeCalculation) {
        this.routeCalculation = routeCalculation;
    }

    public DistanceResponse calculate(BigDecimal originLatitude, BigDecimal originLongitude,
                                    BigDecimal destinationLatitude, BigDecimal destinationLongitude) {
        var route = routeCalculation.calculate(originLatitude, originLongitude,
                destinationLatitude, destinationLongitude);
        return new DistanceResponse(originLatitude + "," + originLongitude,
                destinationLatitude + "," + destinationLongitude,
                BigDecimal.valueOf(route.distanceMeters()).divide(BigDecimal.valueOf(1000), 3, RoundingMode.HALF_UP),
                route.durationText());
    }

}
