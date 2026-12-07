package ar.edu.debates.debate.feature.mediators.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public record AvailabilityRequest(
        @NotNull @Size(min = 1, max = 100) List<@Valid Interval> intervals) {

    public record Interval(@NotNull Instant availableFrom, @NotNull Instant availableUntil) {
    }
}
