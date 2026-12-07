package ar.edu.debates.debate.feature.places.controller;

import ar.edu.debates.debate.feature.places.dto.AuthorizePlaceRequest;
import ar.edu.debates.debate.feature.places.dto.PlaceResponse;
import ar.edu.debates.debate.feature.places.service.PlaceService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class PlaceController {
    private final PlaceService placeService;

    public PlaceController(PlaceService placeService) {
        this.placeService = placeService;
    }

    @PostMapping("/api/v1/places")
    @ResponseStatus(HttpStatus.CREATED)
    public PlaceResponse authorize(@Valid @RequestBody AuthorizePlaceRequest request) {
        return placeService.authorize(request.googlePlaceId());
    }

    @GetMapping("/api/v1/places")
    public List<PlaceResponse> list() {
        return placeService.listAuthorized();
    }
}
