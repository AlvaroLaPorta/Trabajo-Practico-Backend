package ar.edu.debates.common.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Stable HTTP/Outbox contract; role and kind remain strings to avoid sharing context enums. */
public record DebateOffense(
        @NotNull UUID debateId,
        @NotBlank @Size(max = 200) String userSub,
        @NotNull Long categoryId,
        @NotBlank @Pattern(regexp = "DEBATER|MEDIATOR") String role,
        @NotBlank @Pattern(regexp = "LATE_WITHDRAWAL|ABSENCE|AFTER_GRACE") String kind,
        boolean ranked,
        @NotNull Instant occurredAt,
        @NotNull @Size(max = 4) List<@NotBlank @Size(max = 200) String> debaterSubs) {
}
