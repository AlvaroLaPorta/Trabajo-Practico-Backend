package ar.edu.debates.debate.feature.account.service;

import ar.edu.debates.common.api.DebateStatus;
import ar.edu.debates.debate.feature.debates.domain.ParticipantQueueStatus;
import ar.edu.debates.debate.feature.debates.repository.DebateParticipantRepository;
import ar.edu.debates.debate.feature.debates.repository.DebateRepository;
import ar.edu.debates.debate.feature.debates.service.DebateParticipationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.time.Instant;

@Service
public class DebateAccountStatusService {
    private static final EnumSet<DebateStatus> PRE_START_STATES = EnumSet.of(
            DebateStatus.SOLICITADO, DebateStatus.ACEPTANDO, DebateStatus.PROGRAMADO);

    private final DebateRepository debateRepository;
    private final DebateParticipantRepository participantRepository;
    private final DebateParticipationService participationService;

    public DebateAccountStatusService(DebateRepository debateRepository,
                                      DebateParticipantRepository participantRepository,
                                      DebateParticipationService participationService) {
        this.debateRepository = debateRepository;
        this.participantRepository = participantRepository;
        this.participationService = participationService;
    }

    @Transactional
    public void accountStatusChanged(String userSub, String status, Instant occurredAt) {
        if ("ACTIVE".equals(status)) {
            return;
        }
        var debateIds = new java.util.TreeSet<java.util.UUID>();
        participantRepository.findAllByUserSubAndQueueStatusIn(userSub,
                        EnumSet.of(ParticipantQueueStatus.WAITING, ParticipantQueueStatus.ACCEPTED))
                .stream()
                .filter(participant -> PRE_START_STATES.contains(participant.getDebate().getState()))
                .forEach(participant -> debateIds.add(participant.getDebate().getId()));

        debateRepository.findAllByMediatorSubAndStateIn(userSub, PRE_START_STATES)
                .forEach(debate -> debateIds.add(debate.getId()));
        debateIds.forEach(id -> participationService.removeDueToAccountStatus(id, userSub, occurredAt));
    }
}
