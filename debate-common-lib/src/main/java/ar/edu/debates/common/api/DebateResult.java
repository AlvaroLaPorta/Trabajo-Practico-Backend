package ar.edu.debates.common.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Carga del resultado que Debate envía a User; el ID del debate viaja en la URL. */
public record DebateResult(
        @NotNull Long categoryId,
        boolean casual,
        boolean draw,
        @NotNull @Size(min = 2, max = 4) List<@Valid Participant> participants,
        String mediatorSub,
        Integer mediatorMqDelta) {

    public record Participant(
            @NotNull @Size(min = 1, max = 200) String userSub,
            @NotNull @Min(1) Integer placement) {
    }
}
