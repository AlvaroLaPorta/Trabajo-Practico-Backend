package ar.edu.debates.debate.feature.debates.controller;

import ar.edu.debates.common.security.CurrentUser;
import ar.edu.debates.debate.feature.debates.domain.DebateParticipant;
import ar.edu.debates.common.api.DebateStatus;
import ar.edu.debates.debate.feature.debates.dto.CreateDebateRequest;
import ar.edu.debates.debate.feature.debates.dto.DebateResponses;
import ar.edu.debates.debate.feature.debates.dto.ExtendDebateDurationRequest;
import ar.edu.debates.debate.feature.debates.dto.OpenDebateVotingSessionRequest;
import ar.edu.debates.debate.feature.debates.dto.StanceRequest;
import ar.edu.debates.debate.feature.debates.service.CreateDebateCommand;
import ar.edu.debates.debate.feature.debates.service.DebateCommandFacade;
import ar.edu.debates.debate.feature.debates.service.DebateParticipationService;
import ar.edu.debates.debate.feature.debates.service.DebateReadService;
import ar.edu.debates.debate.feature.debates.service.DebateStateService;
import ar.edu.debates.debate.integration.voting.VotingServiceClient;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.UUID;

@RestController
public class DebateController {
    private final DebateReadService readService;
    private final DebateCommandFacade commandFacade;
    private final DebateParticipationService participationService;
    private final DebateStateService stateService;
    private final VotingServiceClient votingServiceClient;

    public DebateController(DebateReadService readService, DebateCommandFacade commandFacade,
                            DebateParticipationService participationService, DebateStateService stateService,
                            VotingServiceClient votingServiceClient) {
        this.readService = readService;
        this.commandFacade = commandFacade;
        this.participationService = participationService;
        this.stateService = stateService;
        this.votingServiceClient = votingServiceClient;
    }

    @PostMapping("/api/v1/debates")
    @ResponseStatus(HttpStatus.CREATED)
    public DebateResponses.Summary createDebate(JwtAuthenticationToken authentication,
                                                @Valid @RequestBody CreateDebateRequest request) {
        var currentUser = CurrentUser.from(authentication);
        return commandFacade.createDebate(new CreateDebateCommand(request.title(), request.description(),
                request.categoryId(), request.placeId(), currentUser.sub(), request.ranked(),
                request.scheduledStart(), request.scheduledEnd(), request.format(), request.meetingUrl(), currentUser));
    }

    @GetMapping("/api/v1/debates")
    public Page<DebateResponses.Summary> findDebates(@RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) DebateStatus state, @RequestParam(required = false) Instant startsAfter,
            @RequestParam(required = false) Instant startsBefore, @PageableDefault(size = 20) Pageable pageable) {
        return readService.findDebates(categoryId, state, startsAfter, startsBefore, pageable);
    }

   @GetMapping("/api/v1/debates/{id}")
    public DebateResponses.Details getDetails(org.springframework.security.core.Authentication authentication,
                                              @PathVariable UUID id) {
        if (authentication instanceof JwtAuthenticationToken jwtAuth && jwtAuth.isAuthenticated()) {
            String sub = CurrentUser.from(jwtAuth).sub();
            boolean isAdmin = jwtAuth.getAuthorities().stream()
                    .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
            return readService.getDetails(id, sub, isAdmin);
        }
        return readService.getDetails(id, null, false);
    }
    @PostMapping("/api/v1/debates/{id}/join")
    @ResponseStatus(HttpStatus.CREATED)
    public DebateResponses.Participant join(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        return toParticipant(participationService.joinDebate(id, CurrentUser.from(authentication)));
    }

    @PostMapping("/api/v1/debates/{id}/leave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        participationService.leaveDebate(id, CurrentUser.from(authentication).sub());
    }

    @PutMapping("/api/v1/debates/{id}/stance")
    public DebateResponses.Participant updateStance(JwtAuthenticationToken authentication, @PathVariable UUID id,
                                                     @Valid @RequestBody StanceRequest request) {
        return toParticipant(participationService.updateStance(
                id, CurrentUser.from(authentication).sub(), request.posture()));
    }

    @PostMapping("/api/v1/debates/{id}/close")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void closeDiscussion(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        stateService.closeDiscussion(id, CurrentUser.from(authentication).sub());
    }

    @PutMapping("/api/v1/debates/{id}/duration")
    public DebateResponses.Summary extendDuration(JwtAuthenticationToken authentication, @PathVariable UUID id,
            @Valid @RequestBody ExtendDebateDurationRequest request) {
        String sub = CurrentUser.from(authentication).sub();
        stateService.extendDuration(id, sub, request.additionalMinutes());
        return readService.getDetails(id, sub, false).debate();
    }
    
    @PostMapping("/api/v1/debates/{id}/voting-sessions")
    @ResponseStatus(HttpStatus.CREATED)
    public VotingServiceClient.OpenedVotingSession openVotingSession(JwtAuthenticationToken authentication,
            @PathVariable UUID id, @Valid @RequestBody OpenDebateVotingSessionRequest request) {
        String mediatorSub = CurrentUser.from(authentication).sub();
        stateService.assertMediatorCanOpenVotingSession(id, mediatorSub);
        return votingServiceClient.openSession(id, mediatorSub, request.durationMinutes());
    }

    private static DebateResponses.Participant toParticipant(DebateParticipant participant) {
        return new DebateResponses.Participant(participant.getUserSub(), participant.getQueueStatus(),
                participant.getQueuePosition(), participant.getPosture(), participant.getJoinedAt());
    }
}
