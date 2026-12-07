package ar.edu.debates.debate.feature.mediators.controller;

import ar.edu.debates.common.security.CurrentUser;
import ar.edu.debates.debate.feature.debates.service.DebateParticipationService;
import ar.edu.debates.debate.feature.mediators.dto.AvailabilityRequest;
import ar.edu.debates.debate.feature.mediators.service.MediatorAvailabilityService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
public class MediatorController {
    private final MediatorAvailabilityService availabilityService;
    private final DebateParticipationService participationService;

    public MediatorController(MediatorAvailabilityService availabilityService,
                              DebateParticipationService participationService) {
        this.availabilityService = availabilityService;
        this.participationService = participationService;
    }

    @PostMapping("/api/v1/debates/{id}/mediator/decline")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decline(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        participationService.leaveDebate(id, CurrentUser.from(authentication).sub());
    }

    @GetMapping("/api/v1/mediators")
    public List<String> listAvailable() {
        return availabilityService.getAvailableMediators();
    }

    @GetMapping("/api/v1/mediators/curated")
    public List<String> listCurated() {
        return availabilityService.getCuratedMediators();
    }

    @PutMapping("/api/v1/mediators/curated/{sub}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void addCurated(@PathVariable String sub) {
        availabilityService.addMediator(sub);
    }

    @DeleteMapping("/api/v1/mediators/curated/{sub}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeCurated(@PathVariable String sub) {
        availabilityService.removeMediator(sub);
    }

    @PutMapping("/api/v1/mediators/me/availability")
    public List<AvailabilityResponse> updateAvailability(JwtAuthenticationToken authentication,
                                                          @Valid @RequestBody AvailabilityRequest request) {
        return availabilityService.replaceAvailability(CurrentUser.from(authentication).sub(), request).stream()
                .map(availability -> new AvailabilityResponse(
                        availability.getAvailableFrom(), availability.getAvailableUntil()))
                .toList();
    }

    public record AvailabilityResponse(Instant availableFrom, Instant availableUntil) { }
}
