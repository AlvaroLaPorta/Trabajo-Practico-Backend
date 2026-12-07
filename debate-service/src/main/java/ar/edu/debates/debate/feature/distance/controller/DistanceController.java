package ar.edu.debates.debate.feature.distance.controller;

import ar.edu.debates.debate.feature.distance.dto.DistanceResponse;
import ar.edu.debates.debate.feature.distance.service.DistanceService;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;

@RestController
@Validated
public class DistanceController {
    private final DistanceService distanceService;

    public DistanceController(DistanceService distanceService) {
        this.distanceService = distanceService;
    }

    @GetMapping("/api/v1/distance")
    public DistanceResponse calculate(
            @RequestParam @DecimalMin("-90.0") @DecimalMax("90.0") BigDecimal originLatitude,
            @RequestParam @DecimalMin("-180.0") @DecimalMax("180.0") BigDecimal originLongitude,
            @RequestParam @DecimalMin("-90.0") @DecimalMax("90.0") BigDecimal destinationLatitude,
            @RequestParam @DecimalMin("-180.0") @DecimalMax("180.0") BigDecimal destinationLongitude) {
        return distanceService.calculate(originLatitude, originLongitude,
                destinationLatitude, destinationLongitude);
    }
}
