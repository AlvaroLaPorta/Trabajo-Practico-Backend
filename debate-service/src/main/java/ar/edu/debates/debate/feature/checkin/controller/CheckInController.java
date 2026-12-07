package ar.edu.debates.debate.feature.checkin.controller;

import ar.edu.debates.common.security.CurrentUser;
import ar.edu.debates.debate.feature.checkin.domain.CheckIn;
import ar.edu.debates.debate.feature.checkin.dto.GpsCheckInRequest;
import ar.edu.debates.debate.feature.checkin.dto.ManualCheckInRequest;
import ar.edu.debates.debate.feature.checkin.service.DebateCheckInService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
public class CheckInController {
    private final DebateCheckInService checkInService;

    public CheckInController(DebateCheckInService checkInService) {
        this.checkInService = checkInService;
    }

    @PostMapping("/api/v1/debates/{id}/check-in")
    @ResponseStatus(HttpStatus.CREATED)
    public CheckInResponse checkIn(JwtAuthenticationToken authentication, @PathVariable UUID id,
                                   @Valid @RequestBody GpsCheckInRequest request) {
        return toResponse(checkInService.recordGps(id, CurrentUser.from(authentication).sub(),
                request.latitude(), request.longitude()));
    }

    @PostMapping("/api/v1/debates/{id}/check-in/manual")
    @ResponseStatus(HttpStatus.CREATED)
    public CheckInResponse manualCheckIn(JwtAuthenticationToken authentication, @PathVariable UUID id,
                                         @Valid @RequestBody ManualCheckInRequest request) {
        return toResponse(checkInService.recordManual(id, CurrentUser.from(authentication).sub(),
                request.attendeeSub()));
    }

    private static CheckInResponse toResponse(CheckIn checkIn) {
        return new CheckInResponse(checkIn.getId(), checkIn.getDebate().getId(), checkIn.getUserSub(),
                checkIn.getMethod(), checkIn.getCheckedAt());
    }

    public record CheckInResponse(UUID id, UUID debateId, String userSub,
                                  ar.edu.debates.debate.feature.checkin.domain.CheckInMethod method,
                                  Instant checkedAt) { }
}
