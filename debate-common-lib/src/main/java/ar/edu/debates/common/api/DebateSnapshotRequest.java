package ar.edu.debates.common.api;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/** Datos de un debate que Debate sincroniza con Voting antes de votar. */
public record DebateSnapshotRequest(
        @NotNull Long categoryId,
        @NotBlank @Size(max = 200) String title,
        @NotNull @JsonFormat(shape = JsonFormat.Shape.STRING) Instant scheduledStart,
        @NotNull @Size(min = 3, max = 5) List<@Valid Participant> participants) {

    public record Participant(
            @NotBlank @Size(max = 200) String userSub,
            @NotNull SnapshotRole role,
            @Size(max = 80) String displayName,
            @Size(max = 4000) String posture) {
    }
}
