package ar.edu.debates.debate.feature.debates.service;

import ar.edu.debates.debate.feature.mediators.port.out.MediatorEligibilityPort;
import ar.edu.debates.debate.feature.mediators.repository.MediatorAvailabilityRepository;
import ar.edu.debates.debate.integration.voting.VotingServiceClient;
import ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher;
import ar.edu.debates.debate.feature.outbox.service.VotingWithdrawalOutbox;
import ar.edu.debates.debate.shared.exception.DebateConflictException;
import ar.edu.debates.debate.shared.exception.DebateDomainException;
import ar.edu.debates.debate.shared.exception.DebateNotFoundException;

import ar.edu.debates.debate.feature.categories.domain.Category;
import ar.edu.debates.common.api.CreatorRole;
import ar.edu.debates.debate.feature.debates.domain.Debate;
import ar.edu.debates.common.api.DebateFormat;
import ar.edu.debates.common.api.DebateStatus;
import ar.edu.debates.common.security.CurrentUser;
import ar.edu.debates.debate.feature.mediators.service.MediatorMqEligibilityPolicy;
import ar.edu.debates.debate.feature.debates.domain.ParticipantQueueStatus;
import ar.edu.debates.debate.feature.places.domain.Place;
import ar.edu.debates.debate.feature.debates.domain.DebateParticipant;
import ar.edu.debates.debate.feature.categories.repository.CategoryRepository;
import ar.edu.debates.debate.feature.debates.repository.DebateParticipantRepository;
import ar.edu.debates.debate.feature.debates.repository.DebateRepository;
import ar.edu.debates.debate.feature.places.repository.PlaceRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class DebateParticipationService {
    private static final int MAX_DEBATERS = 4;
    private static final int MAX_RANKED_DQ_DELTA = 20;
    private static final Duration MINIMUM_CREATION_LEAD = Duration.ofHours(1);
    private static final Duration MEDIATOR_ASSIGNMENT_CUTOFF = Duration.ofMinutes(20);

    private final DebateRepository debateRepository;
    private final DebateParticipantRepository participantRepository;
    private final CategoryRepository categoryRepository;
    private final PlaceRepository placeRepository;
    private final MediatorEligibilityPort eligibilityClient;
    private final MediatorAvailabilityRepository availabilityRepository;
    private final VotingServiceClient votingServiceClient;
    private final OffenseOutboxPublisher offenses;
    private final VotingWithdrawalOutbox votingWithdrawals;

    public DebateParticipationService(DebateRepository debateRepository,
                                      DebateParticipantRepository participantRepository,
                                      CategoryRepository categoryRepository,
                                      PlaceRepository placeRepository,
                                      MediatorEligibilityPort eligibilityClient,
                                      MediatorAvailabilityRepository availabilityRepository,
                                      VotingServiceClient votingServiceClient,
                                      OffenseOutboxPublisher offenses,
                                      VotingWithdrawalOutbox votingWithdrawals) {
        this.debateRepository = debateRepository;
        this.participantRepository = participantRepository;
        this.categoryRepository = categoryRepository;
        this.placeRepository = placeRepository;
        this.eligibilityClient = eligibilityClient;
        this.availabilityRepository = availabilityRepository;
        this.votingServiceClient = votingServiceClient;
        this.offenses = offenses;
        this.votingWithdrawals = votingWithdrawals;
    }

    @Transactional
    public Debate createDebate(CreateDebateCommand command) {
        validateCreate(command);
        Category category = categoryRepository.findById(command.categoryId())
                .filter(Category::isActive)
                .orElseThrow(() -> new DebateDomainException("La categoría no existe o está inactiva"));
        DebateFormat format = command.format() == null ? DebateFormat.PRESENCIAL : command.format();
        Place place = format == DebateFormat.PRESENCIAL
                ? placeRepository.findById(command.placeId())
                    .filter(Place::isActive)
                    .orElseThrow(() -> new DebateDomainException("El lugar no existe o está inactivo"))
                : null;

        if (command.identity() != null) {
            eligibilityClient.assertDebaterEligible(command.identity(), category.getId(), command.ranked());
        } else {
            eligibilityClient.assertDebaterEligible(command.creatorSub(), category.getId(), command.ranked());
        }
        Debate debate = debateRepository.save(new Debate(
                command.title().trim(), command.description(), category, place,
                command.creatorSub(), CreatorRole.DEBATTER, command.ranked(),
                command.scheduledStart(), command.scheduledEnd(), format,
                format == DebateFormat.VIRTUAL ? command.meetingUrl().trim() : null));
        DebateParticipant creator = new DebateParticipant(debate, command.creatorSub(), 0);
        creator.accept();
        participantRepository.save(creator);
        return debate;
    }

    @Transactional
    public int assignWaitingMediators(Instant now) {
        List<Debate> waiting = debateRepository.findAllByStateAndScheduledStartAfter(
                DebateStatus.SOLICITADO, now.plus(MEDIATOR_ASSIGNMENT_CUTOFF));
        int assigned = 0;
        for (Debate candidate : waiting) {
            Debate debate = getDebateForUpdate(candidate.getId());
            if (debate.getMediatorSub() == null && assignMediator(debate)) assigned++;
        }
        return assigned;
    }

    @Transactional
    public DebateParticipant joinDebate(UUID debateId, String userSub) {
        return joinDebate(debateId, new CurrentUser(userSub, null, null, false));
    }

    @Transactional
    public DebateParticipant joinDebate(UUID debateId, CurrentUser identity) {
        String userSub = identity.sub();
        Debate debate = getDebateForUpdate(debateId);
        Instant now = Instant.now();
        if ((debate.getState() != DebateStatus.SOLICITADO && debate.getState() != DebateStatus.ACEPTANDO)
                || !now.isBefore(debate.getScheduledStart().minus(Duration.ofMinutes(30)))) {
            throw new DebateConflictException("La inscripcion ya esta cerrada");
        }
        if (userSub == null || userSub.isBlank()) {
            throw new DebateDomainException("El usuario es obligatorio");
        }
        if (participantRepository.existsByDebateIdAndUserSub(debateId, userSub)
                || userSub.equals(debate.getMediatorSub())) {
            throw new DebateConflictException("El usuario ya participa o media este debate");
        }
        if (participantRepository.existsUserCommitmentOverlap(
                userSub, debate.getScheduledStart(), debate.getScheduledEnd())) {
            throw new DebateConflictException("El usuario ya tiene otro compromiso horario");
        }

        if (identity.username() != null && identity.email() != null) {
            eligibilityClient.assertDebaterEligible(identity, debate.getCategory().getId(), debate.isRanked());
        } else {
            eligibilityClient.assertDebaterEligible(userSub, debate.getCategory().getId(), debate.isRanked());
        }
        validateRankedDelta(debate, userSub);

        long queuePosition = participantRepository.findTopByDebateIdOrderByQueuePositionDesc(debateId)
                .map(participant -> participant.getQueuePosition() + 1).orElse(0L);
        DebateParticipant participant = new DebateParticipant(debate, userSub, queuePosition);
        if (participantRepository.countByDebateIdAndQueueStatus(
                debateId, ParticipantQueueStatus.ACCEPTED) < MAX_DEBATERS) {
            participant.accept();
        }
        participantRepository.save(participant);
        if (debate.getMediatorSub() != null) {
            debate.setState(DebateStatus.ACEPTANDO);
        }
        return participant;
    }

    @Transactional
    public void removeDueToAccountStatus(UUID debateId, String userSub, Instant occurredAt) {
        Debate debate = getDebateForUpdate(debateId);
        if (debate.getState() != DebateStatus.SOLICITADO && debate.getState() != DebateStatus.ACEPTANDO
                && debate.getState() != DebateStatus.PROGRAMADO) return;
        if (userSub.equals(debate.getMediatorSub())) {
            if (occurredAt != null && debate.getMediatorClaimedAt() != null
                    && debate.getMediatorClaimedAt().isAfter(occurredAt)) return;
        } else {
            var participant = participantRepository.findByDebateIdAndUserSub(debateId, userSub).orElse(null);
            if (participant == null || participant.getQueueStatus() == ParticipantQueueStatus.WITHDRAWN
                    || (occurredAt != null && participant.getJoinedAt().isAfter(occurredAt))) return;
        }
        leaveDebateInternal(debateId, userSub, false);
    }

    @Transactional
    public void leaveDebate(UUID debateId, String userSub) {
        leaveDebateInternal(debateId, userSub, true);
    }

    private void leaveDebateInternal(UUID debateId, String userSub, boolean voluntary) {
        Debate debate = getDebateForUpdate(debateId);
        Instant now = Instant.now();
        boolean wasRunning = debate.getState() == DebateStatus.EN_CURSO;
        if (debate.getState() == DebateStatus.VOTACION
                || debate.getState() == DebateStatus.FINALIZADO
                || debate.getState() == DebateStatus.CANCELADO) {
            throw new DebateConflictException("No se puede abandonar el debate en su estado actual");
        }
        if (userSub.equals(debate.getMediatorSub())) {
            if (voluntary && !now.isBefore(debate.getScheduledStart().minus(Duration.ofMinutes(40)))) {
                offenses.publish(debate, userSub, "MEDIATOR", "LATE_WITHDRAWAL", now,
                        acceptedParticipants(debateId));
            }
            if (wasRunning) votingWithdrawals.cancel(debateId, now);
            else if (debate.getState() == DebateStatus.PROGRAMADO) votingServiceClient.cancelSnapshot(debateId);
            debate.unclaimMediator();
            if (!now.isBefore(debate.getScheduledStart().minus(MEDIATOR_ASSIGNMENT_CUTOFF))) {
                debate.setState(DebateStatus.CANCELADO);
            } else {
                debate.setState(DebateStatus.SOLICITADO);
                assignMediator(debate, userSub);
            }
            return;
        }
        DebateParticipant participant = participantRepository.findByDebateIdAndUserSub(debateId, userSub)
                .orElseThrow(() -> new DebateDomainException("El usuario no esta inscripto en el debate"));
        boolean wasAccepted = participant.getQueueStatus() == ParticipantQueueStatus.ACCEPTED;
        if (voluntary && wasAccepted && !now.isBefore(debate.getScheduledStart().minus(Duration.ofMinutes(20)))) {
            String kind = now.isAfter(debate.getScheduledStart().plus(DebateStateService.CHECK_IN_GRACE))
                    ? "AFTER_GRACE" : "LATE_WITHDRAWAL";
            offenses.publish(debate, userSub, "DEBATER", kind, now, acceptedParticipants(debateId));
        }
        boolean beforeJoinClose = now.isBefore(debate.getScheduledStart().minus(Duration.ofMinutes(30)));
        if (userSub.equals(debate.getCreatorSub())) {
            if (wasRunning) votingWithdrawals.cancel(debateId, now);
            else if (debate.getState() == DebateStatus.PROGRAMADO) votingServiceClient.cancelSnapshot(debateId);
            debate.setState(DebateStatus.CANCELADO);
        }
        if (!wasRunning) participant.withdrawBeforeStart();
        participant.setQueueStatus(ParticipantQueueStatus.WITHDRAWN);
        if (wasAccepted && beforeJoinClose && debate.getState() != DebateStatus.CANCELADO) promoteWaitingDebater(debate);
        if (debate.getState() == DebateStatus.PROGRAMADO || debate.getState() == DebateStatus.EN_CURSO) {
            long accepted = participantRepository.countByDebateIdAndQueueStatus(
                    debateId, ParticipantQueueStatus.ACCEPTED);
            if (accepted < 2) {
                if (wasRunning) votingWithdrawals.cancel(debateId, now);
                else votingServiceClient.cancelSnapshot(debateId);
                debate.setState(DebateStatus.CANCELADO);
            } else if (wasRunning) {
                if (wasAccepted) votingWithdrawals.withdraw(debateId, userSub, now);
            } else {
                synchronizeProgrammedSnapshot(debate);
            }
        }
    }

    private List<DebateParticipant> acceptedParticipants(UUID debateId) {
        return participantRepository.findByDebateIdAndQueueStatusOrderByQueuePositionAsc(
                debateId, ParticipantQueueStatus.ACCEPTED, PageRequest.of(0, MAX_DEBATERS));
    }

    @Transactional
    public DebateParticipant updateStance(UUID debateId, String userSub, String posture) {
        Debate debate = getDebateForUpdate(debateId);
        if (debate.getState() == DebateStatus.EN_CURSO
                || debate.getState() == DebateStatus.VOTACION
                || debate.getState() == DebateStatus.FINALIZADO
                || debate.getState() == DebateStatus.CANCELADO) {
            throw new DebateConflictException("No se puede cambiar la postura en el estado actual");
        }
        if (posture == null || posture.isBlank() || posture.length() > 4000) {
            throw new DebateDomainException("La postura debe tener entre 1 y 4000 caracteres");
        }
        DebateParticipant participant = participantRepository.findByDebateIdAndUserSub(debateId, userSub)
                .filter(p -> p.getQueueStatus() != ParticipantQueueStatus.WITHDRAWN)
                .orElseThrow(() -> new DebateDomainException("El usuario no está inscripto en el debate"));
        participant.setPosture(posture.trim());
        if (debate.getState() == DebateStatus.PROGRAMADO) {
            synchronizeProgrammedSnapshot(debate);
        }
        return participant;
    }

    private void promoteWaitingDebater(Debate debate) {
        long accepted = participantRepository.countByDebateIdAndQueueStatus(
                debate.getId(), ParticipantQueueStatus.ACCEPTED);
        if (accepted >= MAX_DEBATERS) return;
        List<DebateParticipant> waiting = participantRepository
                .findByDebateIdAndQueueStatusOrderByQueuePositionAsc(
                        debate.getId(), ParticipantQueueStatus.WAITING, PageRequest.of(0, MAX_DEBATERS));
        for (DebateParticipant candidate : waiting) {
            if (rankedDeltaAllowed(debate, candidate.getUserSub())) {
                candidate.accept();
                return;
            }
        }
    }

    private boolean assignMediator(Debate debate) {
        return assignMediator(debate, null);
    }

    private boolean assignMediator(Debate debate, String excludedSub) {
        if (debate.getScheduledEnd() == null || debate.getMediatorSub() != null) return false;
        List<String> available = availabilityRepository
                .findAllByActiveTrueAndAvailableFromLessThanEqualAndAvailableUntilGreaterThanEqualOrderByMediatorSubAsc(
                        debate.getScheduledStart(), debate.getScheduledEnd())
                .stream().map(availability -> availability.getMediatorSub()).distinct().toList();
        List<String> candidates = available.stream()
                .filter(sub -> !sub.equals(debate.getCreatorSub()))
                .filter(sub -> !sub.equals(excludedSub))
                .filter(sub -> !participantRepository.existsByDebateIdAndUserSub(debate.getId(), sub))
                .filter(sub -> !debateRepository.existsMediatorCommitmentOverlap(
                        sub, debate.getScheduledStart(), debate.getScheduledEnd()))
                .toList();
        int minimumMqPoints = 0;
        if (debate.isRanked()) {
            List<DebateParticipant> acceptedDebaters = participantRepository
                    .findByDebateIdAndQueueStatusOrderByQueuePositionAsc(
                            debate.getId(), ParticipantQueueStatus.ACCEPTED, PageRequest.of(0, MAX_DEBATERS));
            if (!acceptedDebaters.isEmpty()) {
                long dqTotal = 0;
                for (DebateParticipant debater : acceptedDebaters) {
                    dqTotal += eligibilityClient.getDqPoints(debater.getUserSub(), debate.getCategory().getId());
                }
                minimumMqPoints = MediatorMqEligibilityPolicy.minimumMqForAverageDq(
                        Math.toIntExact(dqTotal / acceptedDebaters.size()));
            }
        }
        List<String> eligible = eligibilityClient.eligibleMediatorSubs(
                debate.getCategory().getId(), candidates, debate.isRanked(), minimumMqPoints);
        if (eligible.isEmpty()) return false;
        String mediatorSub = eligible.get(ThreadLocalRandom.current().nextInt(eligible.size()));
        debate.claimMediator(mediatorSub, Instant.now());
        debate.setState(DebateStatus.ACEPTANDO);
        return true;
    }

    private void validateRankedDelta(Debate debate, String userSub) {
        if (debate.isRanked() && !rankedDeltaAllowed(debate, userSub)) {
            throw new DebateDomainException("La diferencia de puntos DQ supera el maximo permitido de 20");
        }
    }

    private boolean rankedDeltaAllowed(Debate debate, String userSub) {
        if (!debate.isRanked()) return true;
        List<DebateParticipant> accepted = participantRepository
                .findByDebateIdAndQueueStatusOrderByQueuePositionAsc(
                        debate.getId(), ParticipantQueueStatus.ACCEPTED, PageRequest.of(0, MAX_DEBATERS));
        if (accepted.isEmpty()) return true;
        int candidateDq = eligibilityClient.getDqPoints(userSub, debate.getCategory().getId());
        for (DebateParticipant participant : accepted) {
            int currentDq = eligibilityClient.getDqPoints(
                    participant.getUserSub(), debate.getCategory().getId());
            if (Math.abs(currentDq - candidateDq) > MAX_RANKED_DQ_DELTA) return false;
        }
        return true;
    }

    private Debate getDebateForUpdate(UUID debateId) {
        return debateRepository.findByIdForUpdate(debateId)
                .orElseThrow(() -> new DebateNotFoundException("No existe el debate solicitado"));
    }

    private void synchronizeProgrammedSnapshot(Debate debate) {
        var participants = participantRepository.findByDebateIdAndQueueStatusOrderByQueuePositionAsc(
                debate.getId(), ParticipantQueueStatus.ACCEPTED, PageRequest.of(0, MAX_DEBATERS));
        if (debate.getMediatorSub() == null || participants.size() < 2) {
            votingServiceClient.cancelSnapshot(debate.getId());
            if (debate.getMediatorSub() != null) {
                debate.setState(DebateStatus.ACEPTANDO);
            }
            return;
        }
        votingServiceClient.synchronizeSnapshot(
                debate.getId(), DebateStateService.snapshotRequest(debate, participants));
    }

    private static void validateCreate(CreateDebateCommand command) {
        if (command == null || command.title() == null || command.title().isBlank()
                || command.title().length() > 200 || command.categoryId() == null
                || command.creatorSub() == null
                || command.creatorSub().isBlank()
                || command.scheduledStart() == null
                || !command.scheduledStart().isAfter(Instant.now().plus(MINIMUM_CREATION_LEAD))
                || command.scheduledEnd() == null
                || !command.scheduledEnd().isAfter(command.scheduledStart())) {
            throw new DebateDomainException("Los datos del debate son inválidos");
        }
        DebateFormat format = command.format() == null ? DebateFormat.PRESENCIAL : command.format();
        if (format == DebateFormat.PRESENCIAL) {
            if (command.placeId() == null || command.meetingUrl() != null) {
                throw new DebateDomainException("El debate presencial requiere un lugar y no admite enlace virtual");
            }
        } else {
            if (command.ranked() || command.placeId() != null || !isValidMeetingUrl(command.meetingUrl())) {
                throw new DebateDomainException("El debate virtual debe ser casual y tener un enlace HTTP(S), sin lugar presencial");
            }
        }
    }

    private static boolean isValidMeetingUrl(String value) {
        if (value == null || value.isBlank() || value.length() > 2048) return false;
        try {
            var uri = java.net.URI.create(value.trim());
            return ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getUserInfo() == null;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
