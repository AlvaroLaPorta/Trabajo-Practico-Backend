package ar.edu.debates.debate.feature.debates.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record OpenDebateVotingSessionRequest(
        @Min(1) @Max(15) int durationMinutes) {
}
