package ar.edu.debates.debate.feature.checkin.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ManualCheckInRequest(@NotBlank @Size(max = 200) String attendeeSub) {
}
