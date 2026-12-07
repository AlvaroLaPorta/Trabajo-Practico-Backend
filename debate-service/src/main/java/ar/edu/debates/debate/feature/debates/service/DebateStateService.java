package ar.edu.debates.debate.feature.debates.service;

import ar.edu.debates.common.api.DebateSnapshotRequest;
import ar.edu.debates.common.api.SnapshotRole;
import ar.edu.debates.debate.integration.voting.VotingServiceClient;
import ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher;
import ar.edu.debates.debate.shared.exception.DebateConflictException;
import ar.edu.debates.debate.shared.exception.DebateDomainException;
import ar.edu.debates.debate.shared.exception.DebateNotFoundException;

import ar.edu.debates.debate.feature.debates.domain.Debate;
import ar.edu.debates.common.api.DebateStatus;
import ar.edu.debates.debate.feature.debates.domain.ParticipantQueueStatus;
import ar.edu.debates.debate.feature.debates.domain.DebateParticipant;
import ar.edu.debates.debate.feature.checkin.repository.CheckInRepository;
import ar.edu.debates.debate.feature.debates.repository.DebateParticipantRepository;
import ar.edu.debates.debate.feature.debates.repository.DebateRepository;
import org.springframework.data.domain.PageRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class DebateStateService {
    private static final Logger log = LoggerFactory.getLogger(DebateStateService.class);
    private static final Duration PROGRAMMING_LEAD_TIME = Duration.ofMinutes(30);
    public static final Duration CHECK_IN_GRACE = Duration.ofMinutes(5);
    private static final int MINIMUM_DEBATERS = 2;

    private final DebateRepository debateRepository;
    private final DebateParticipantRepository participantRepository;
    private final CheckInRepository checkInRepository;
    private final VotingServiceClient votingServiceClient;
    private final TransactionTemplate transactions;
    private final OffenseOutboxPublisher offenses;

    public DebateStateService(DebateRepository debateRepository,
                              DebateParticipantRepository participantRepository,
                              CheckInRepository checkInRepository,
                              VotingServiceClient votingServiceClient,
                              PlatformTransactionManager transactionManager,
                              OffenseOutboxPublisher offenses) {
        this.debateRepository = debateRepository;
        this.participantRepository = participantRepository;
        this.checkInRepository = checkInRepository;
        this.votingServiceClient = votingServiceClient;
        this.transactions = new TransactionTemplate(transactionManager);
        this.offenses = offenses;
    }

    @Transactional
    public boolean programDebate(UUID debateId, Instant now) {
        Debate debate = getDebateForUpdate(debateId);
        if (debate.getState() != DebateStatus.ACEPTANDO
                || debate.getMediatorSub() == null
                || now.isBefore(debate.getScheduledStart().minus(PROGRAMMING_LEAD_TIME))
                || participantRepository.countByDebateIdAndQueueStatus(
                debateId, ParticipantQueueStatus.ACCEPTED) < MINIMUM_DEBATERS) {
            return false;
        }
        var participants = participantRepository.findByDebateIdAndQueueStatusOrderByQueuePositionAsc(
                debateId, ParticipantQueueStatus.ACCEPTED, PageRequest.of(0, 4));
        votingServiceClient.synchronizeSnapshot(debateId, snapshotRequest(debate, participants));
        debate.setState(DebateStatus.PROGRAMADO);
        return true;
    }

    @Transactional
    public boolean startAtScheduledTime(UUID debateId, Instant now) {
        Debate debate = getDebateForUpdate(debateId);
        if (debate.getState() != DebateStatus.PROGRAMADO
                || now.isBefore(debate.getScheduledStart())) {
            return false;
        }
        List<DebateParticipant> participants = participantRepository
                .findByDebateIdAndQueueStatusOrderByQueuePositionAsc(
                        debateId, ParticipantQueueStatus.ACCEPTED, PageRequest.of(0, 4));
        List<DebateParticipant> withStance = participants.stream()
                .filter(participant -> participant.getPosture() != null && !participant.getPosture().isBlank())
                .toList();
        participants.stream()
                .filter(participant -> participant.getPosture() == null || participant.getPosture().isBlank())
                .forEach(participant -> {
                    participant.withdrawBeforeStart();
                    participant.setQueueStatus(ParticipantQueueStatus.WITHDRAWN);
                });

        if (debate.getMediatorSub() == null || withStance.size() < MINIMUM_DEBATERS) {
            if (debate.getState() == DebateStatus.PROGRAMADO) {
                votingServiceClient.cancelSnapshot(debateId);
            }
            debate.setState(DebateStatus.CANCELADO);
            return true;
        }
        if (withStance.size() != participants.size()) {
            votingServiceClient.synchronizeSnapshot(debateId, snapshotRequest(debate, withStance));
        }
        boolean ended = debate.getScheduledEnd() != null && !now.isBefore(debate.getScheduledEnd());
        if (ended && now.isBefore(debate.getScheduledStart().plus(CHECK_IN_GRACE))) {
            votingServiceClient.cancelSnapshot(debateId);
            debate.setState(DebateStatus.CANCELADO);
            return true;
        }
        var present = withStance.stream().filter(participant ->
                checkInRepository.existsByDebateIdAndUserSub(debateId, participant.getUserSub())).toList();
        boolean mediatorPresent = checkInRepository.existsByDebateIdAndUserSub(debateId, debate.getMediatorSub());
        if (!mediatorPresent || present.size() != withStance.size()) {
            if (now.isBefore(debate.getScheduledStart().plus(CHECK_IN_GRACE))) {
                return false;
            }
            Instant absenceAt = debate.getScheduledStart().plus(CHECK_IN_GRACE);
            if (!mediatorPresent) {
                offenses.publish(debate, debate.getMediatorSub(), "MEDIATOR", "ABSENCE", absenceAt, withStance);
            }
            withStance.stream().filter(participant -> !present.contains(participant))
                    .forEach(participant -> offenses.publish(debate, participant.getUserSub(),
                            "DEBATER", "ABSENCE", absenceAt, withStance));
            if (ended || !mediatorPresent || present.size() < MINIMUM_DEBATERS) {
                votingServiceClient.cancelSnapshot(debateId);
                debate.setState(DebateStatus.CANCELADO);
                return true;
            }
            withStance.stream().filter(participant -> !present.contains(participant))
                    .forEach(participant -> {
                        participant.withdrawBeforeStart();
                        participant.setQueueStatus(ParticipantQueueStatus.WITHDRAWN);
                    });
            votingServiceClient.synchronizeSnapshot(debateId, snapshotRequest(debate, present));
        }
        if (ended) {
            votingServiceClient.cancelSnapshot(debateId);
            debate.setState(DebateStatus.CANCELADO);
            return true;
        }
        debate.setState(DebateStatus.EN_CURSO);
        return true;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public int processScheduledTransitions(Instant now) {
        int transitions = transactions.execute(status -> cancelExpiredRequests(now));
        List<Debate> due = debateRepository
                .findAllByStateInAndScheduledStartLessThanEqualOrderByScheduledStartAsc(
                        List.of(DebateStatus.SOLICITADO, DebateStatus.ACEPTANDO, DebateStatus.PROGRAMADO),
                        now.plus(PROGRAMMING_LEAD_TIME));
        for (Debate candidate : due) {
            try {
                transitions += transactions.execute(status -> {
                    if (cancelAtDeadlines(candidate.getId(), now)) {
                        return 1;
                    }
                    int changed = programDebate(candidate.getId(), now) ? 1 : 0;
                    if (!candidate.getScheduledStart().isAfter(now)
                            && startAtScheduledTime(candidate.getId(), now)) {
                        changed++;
                    }
                    return changed;
                });
            } catch (RuntimeException exception) {
                log.error("No se pudo procesar la transición del debate {}", candidate.getId(), exception);
            }
        }
        for (Debate candidate : debateRepository.findAllByStateAndScheduledEndLessThanEqual(
                DebateStatus.EN_CURSO, now)) {
            try {
                if (Boolean.TRUE.equals(transactions.execute(status -> closeAtScheduledEnd(candidate.getId(), now)))) {
                    transitions++;
                }
            } catch (RuntimeException exception) {
                log.error("No se pudo cerrar el debate {} al finalizar su horario", candidate.getId(), exception);
            }
        }
        return transitions;
    }

    @Transactional
    public boolean cancelAtDeadlines(UUID debateId, Instant now) {
        Debate debate = getDebateForUpdate(debateId);
        if (debate.getState() != DebateStatus.SOLICITADO && debate.getState() != DebateStatus.ACEPTANDO) {
            return false;
        }
        if (debate.getMediatorSub() == null
                && !now.isBefore(debate.getScheduledStart().minus(Duration.ofMinutes(20)))) {
            debate.setState(DebateStatus.CANCELADO);
            return true;
        }
        if (!now.isBefore(debate.getScheduledStart().minus(Duration.ofMinutes(15)))
                && participantRepository.countByDebateIdAndQueueStatus(
                        debateId, ParticipantQueueStatus.ACCEPTED) < MINIMUM_DEBATERS) {
            debate.setState(DebateStatus.CANCELADO);
            return true;
        }
        return false;
    }

    @Transactional
    public boolean closeAtScheduledEnd(UUID debateId, Instant now) {
        Debate debate = getDebateForUpdate(debateId);
        if (debate.getState() != DebateStatus.EN_CURSO || debate.getScheduledEnd() == null
                || now.isBefore(debate.getScheduledEnd())) {
            return false;
        }
        votingServiceClient.closeRegularSessions(debateId);
        debate.setState(DebateStatus.VOTACION);
        return true;
    }

    @Transactional
    public void closeDiscussion(UUID debateId, String mediatorSub) {
        Debate debate = getDebateForUpdate(debateId);
        requireMediator(debate, mediatorSub);
        if (debate.getState() != DebateStatus.EN_CURSO) {
            throw new DebateConflictException("Solo se puede cerrar una discusión en curso");
        }
        votingServiceClient.closeRegularSessions(debateId);
        debate.setState(DebateStatus.VOTACION);
    }

    @Transactional
    public Instant extendDuration(UUID debateId, String mediatorSub, int additionalMinutes) {
        if (additionalMinutes < 1) {
            throw new DebateConflictException("La extensión debe ser de al menos un minuto");
        }
        Debate debate = getDebateForUpdate(debateId);
        requireMediator(debate, mediatorSub);
        Instant previousEnd = debate.getScheduledEnd();
        if (debate.getState() != DebateStatus.EN_CURSO || previousEnd == null
                || Instant.now().isBefore(previousEnd)) {
            throw new DebateConflictException("La duración solo se puede extender al finalizar el tiempo asignado");
        }

        Instant extendedEnd = previousEnd.plus(Duration.ofMinutes(additionalMinutes));
        for (DebateParticipant participant : participantRepository
                .findByDebateIdAndQueueStatusOrderByQueuePositionAsc(
                        debateId, ParticipantQueueStatus.ACCEPTED, PageRequest.of(0, 4))) {
            if (participantRepository.existsUserCommitmentOverlapDuringExtension(
                    debateId, participant.getUserSub(), previousEnd, extendedEnd)) {
                throw new DebateConflictException("La extensión se superpone con otro compromiso de un debatiente");
            }
        }
        if (debateRepository.existsMediatorCommitmentOverlapDuringExtension(
                debateId, mediatorSub, previousEnd, extendedEnd)) {
            throw new DebateConflictException("La extensión se superpone con otro compromiso del mediador");
        }

        debate.setScheduledEnd(extendedEnd);
        return extendedEnd;
    }

    @Transactional(readOnly = true)
    public void assertMediatorCanOpenVotingSession(UUID debateId, String mediatorSub) {
        Debate debate = debateRepository.findById(debateId)
                .orElseThrow(() -> new DebateNotFoundException("No existe el debate solicitado"));
        requireMediator(debate, mediatorSub);
        if (debate.getState() != DebateStatus.EN_CURSO) {
            throw new DebateConflictException("Las sesiones de votación solo pueden abrirse durante el debate");
        }
    }

    @Transactional
    public void markResultApplied(UUID debateId) {
        Debate debate = getDebateForUpdate(debateId);
        if (debate.getState() != DebateStatus.VOTACION) {
            throw new DebateConflictException("El debate no está esperando la aplicación del resultado");
        }
        debate.setState(DebateStatus.FINALIZADO);
    }

    private Debate getDebateForUpdate(UUID debateId) {
        return debateRepository.findByIdForUpdate(debateId)
                .orElseThrow(() -> new DebateNotFoundException("No existe el debate solicitado"));
    }

    private int cancelExpiredRequests(Instant now) {
        Instant expiry = now.minus(Duration.ofMinutes(5));
        List<Debate> expired = debateRepository.findAllByStateInAndCreatedAtLessThanEqual(
                List.of(DebateStatus.SOLICITADO), expiry);
        int cancelled = 0;
        for (Debate candidate : expired) {
            Debate debate = getDebateForUpdate(candidate.getId());
            long otherDebaters = participantRepository.countByDebateIdAndQueueStatus(
                    debate.getId(), ParticipantQueueStatus.ACCEPTED);
            if (debate.getMediatorSub() == null && debate.getState() == DebateStatus.SOLICITADO
                    && otherDebaters <= 1) {
                debate.setState(DebateStatus.CANCELADO);
                cancelled++;
            }
        }
        List<Debate> mediatorDeadline = debateRepository
                .findAllByStateInAndScheduledStartLessThanEqualOrderByScheduledStartAsc(
                        List.of(DebateStatus.SOLICITADO, DebateStatus.ACEPTANDO, DebateStatus.PROGRAMADO),
                        now.plus(Duration.ofMinutes(20)));
        for (Debate candidate : mediatorDeadline) {
            Debate debate = getDebateForUpdate(candidate.getId());
            if (debate.getMediatorSub() == null && debate.getState() != DebateStatus.CANCELADO) {
                debate.setState(DebateStatus.CANCELADO);
                cancelled++;
            }
        }
        List<Debate> quorumDeadline = debateRepository
                .findAllByStateInAndScheduledStartLessThanEqualOrderByScheduledStartAsc(
                        List.of(DebateStatus.SOLICITADO, DebateStatus.ACEPTANDO, DebateStatus.PROGRAMADO),
                        now.plus(Duration.ofMinutes(15)));
        for (Debate candidate : quorumDeadline) {
            Debate debate = getDebateForUpdate(candidate.getId());
            if (debate.getState() != DebateStatus.CANCELADO
                    && participantRepository.countByDebateIdAndQueueStatus(
                            debate.getId(), ParticipantQueueStatus.ACCEPTED) < MINIMUM_DEBATERS) {
                if (debate.getState() == DebateStatus.PROGRAMADO) {
                    votingServiceClient.cancelSnapshot(debate.getId());
                }
                debate.setState(DebateStatus.CANCELADO);
                cancelled++;
            }
        }
        return cancelled;
    }

    private static void requireMediator(Debate debate, String mediatorSub) {
        if (debate.getMediatorSub() == null || !debate.getMediatorSub().equals(mediatorSub)) {
            throw new DebateDomainException("Solo el mediador asignado puede realizar esta acción");
        }
    }

    static DebateSnapshotRequest snapshotRequest(
            Debate debate, List<DebateParticipant> debaters) {
        List<DebateSnapshotRequest.Participant> participants = debaters.stream()
                .map(participant -> new DebateSnapshotRequest.Participant(
                        participant.getUserSub(), SnapshotRole.DEBATTER,
                        participant.getUserSub(), participant.getPosture()))
                .collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));
        participants.add(new DebateSnapshotRequest.Participant(
                debate.getMediatorSub(), SnapshotRole.MEDIATOR, debate.getMediatorSub(), null));
        return new DebateSnapshotRequest(
                debate.getCategory().getId(), debate.getTitle(),
                debate.getScheduledStart(), participants);
    }
}
