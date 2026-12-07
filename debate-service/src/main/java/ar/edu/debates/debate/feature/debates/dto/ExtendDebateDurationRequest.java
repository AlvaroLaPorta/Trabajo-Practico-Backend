package ar.edu.debates.debate.feature.debates.dto;

import jakarta.validation.constraints.Min;

public record ExtendDebateDurationRequest(@Min(1) int additionalMinutes) {
}
