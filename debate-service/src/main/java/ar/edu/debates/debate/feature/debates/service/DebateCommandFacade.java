package ar.edu.debates.debate.feature.debates.service;

import ar.edu.debates.debate.feature.debates.dto.DebateResponses;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class DebateCommandFacade {
    private final DebateParticipationService participation;
    private final DebateReadService readService;

    public DebateCommandFacade(DebateParticipationService participation, DebateReadService readService) {
        this.participation = participation;
        this.readService = readService;
    }

    @Transactional
    public DebateResponses.Summary createDebate(CreateDebateCommand command) {
        return readService.toSummary(participation.createDebate(command));
    }


}
