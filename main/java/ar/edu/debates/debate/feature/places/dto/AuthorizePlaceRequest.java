package ar.edu.debates.debate.feature.places.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AuthorizePlaceRequest(
        @NotBlank @Size(max = 200) @Pattern(regexp = "[A-Za-z0-9_-]+") String googlePlaceId) {
}
