package ar.edu.debates.debate.feature.categories.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CategoryRequest(@NotBlank @Size(max = 100) String name,
                              @Size(max = 1000) String description,
                              @NotNull Boolean active) { }
