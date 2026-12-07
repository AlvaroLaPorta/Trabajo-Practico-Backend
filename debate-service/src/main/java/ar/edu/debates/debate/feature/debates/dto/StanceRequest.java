package ar.edu.debates.debate.feature.debates.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record StanceRequest(@NotBlank @Size(max = 4000) String posture) {
}
