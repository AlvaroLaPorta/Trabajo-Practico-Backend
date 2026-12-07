package ar.edu.debates.debate.feature.debates.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import ar.edu.debates.common.api.DebateFormat;

import java.time.Instant;
import java.util.UUID;

public record CreateDebateRequest(
        @NotBlank @Size(max = 200) String title,
        @Size(max = 2000) String description,
        @NotNull Long categoryId,
        UUID placeId,
        boolean ranked,
        @NotNull Instant scheduledStart,
        Instant scheduledEnd,
        DebateFormat format,
        @Size(max = 2048) String meetingUrl) {
}
