package ar.edu.debates.common.api;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.time.Instant;

/** Evento que User envía a Debate, con la fecha necesaria para ordenar los cambios. */
public record AccountStatusChanged(
        @NotBlank @Pattern(regexp = "ACTIVE|SUSPENDED|BANNED") String status,
        @NotNull @JsonFormat(shape = JsonFormat.Shape.STRING) Instant occurredAt) {
}
