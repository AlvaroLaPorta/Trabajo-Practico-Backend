package ar.edu.debates.debate.feature.debates.service;

import ar.edu.debates.common.api.DebateResult;
import ar.edu.debates.common.api.DebateResult.Participant;
import ar.edu.debates.debate.integration.voting.VotingServiceClient;
import ar.edu.debates.debate.feature.mediators.port.out.MediatorEligibilityPort;
import ar.edu.debates.debate.shared.exception.DebateDependencyException;
import ar.edu.debates.debate.shared.exception.DebateDomainException;
import ar.edu.debates.debate.shared.exception.DebateNotFoundException;

import ar.edu.debates.debate.feature.debates.domain.Debate;
import ar.edu.debates.debate.feature.debates.domain.DebateParticipant;
import ar.edu.debates.debate.feature.outbox.domain.DebateOutboxEvent;
import ar.edu.debates.debate.feature.outbox.domain.OutboxStatus;
import ar.edu.debates.debate.feature.outbox.service.VotingWithdrawalOutbox;
import ar.edu.debates.common.api.DebateStatus;
import ar.edu.debates.common.api.VotingTally;
import ar.edu.debates.debate.feature.debates.domain.ParticipantQueueStatus;
import ar.edu.debates.debate.feature.outbox.repository.DebateOutboxEventRepository;
import ar.edu.debates.debate.feature.debates.repository.DebateParticipantRepository;
import ar.edu.debates.debate.feature.debates.repository.DebateRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.domain.PageRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

@Service
public class DebateResultFinalizationService {
    private static final Logger log = LoggerFactory.getLogger(DebateResultFinalizationService.class);
    private static final String RESULT_EVENT_TYPE = "DEBATE_RESULT";

    private final DebateRepository debateRepository;
    private final DebateParticipantRepository participantRepository;
    private final DebateOutboxEventRepository outboxRepository;
    private final VotingServiceClient votingServiceClient;
    private final MediatorEligibilityPort eligibilityClient;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactions;

    public DebateResultFinalizationService(
            DebateRepository debateRepository,
            DebateParticipantRepository participantRepository,
            DebateOutboxEventRepository outboxRepository,
            VotingServiceClient votingServiceClient,
            MediatorEligibilityPort eligibilityClient,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager) {
        this.debateRepository = debateRepository;
        this.participantRepository = participantRepository;
        this.outboxRepository = outboxRepository;
        this.votingServiceClient = votingServiceClient;
        this.eligibilityClient = eligibilityClient;
        this.objectMapper = objectMapper;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public int enqueueFinalizedResults() {
        List<Debate> debates = debateRepository.findAllByState(DebateStatus.VOTACION);
        int enqueued = 0;
        for (Debate candidate : debates) {
            try {
                if (enqueueFinalizedResult(candidate.getId())) {
                    enqueued++;
                }
            } catch (RuntimeException exception) {
                log.error("No se pudo consolidar el resultado del debate {}", candidate.getId(), exception);
            }
        }
        return enqueued;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public boolean enqueueFinalizedResult(UUID debateId) {
        Debate candidate = debateRepository.findById(debateId)
                .orElseThrow(() -> new DebateNotFoundException("No existe el debate solicitado"));
        if (candidate.getState() != DebateStatus.VOTACION
                || outboxRepository.existsByAggregateIdAndEventType(debateId, RESULT_EVENT_TYPE)
                || outboxRepository.existsByAggregateIdAndEventTypeAndStatusNot(
                        debateId, VotingWithdrawalOutbox.WITHDRAW, OutboxStatus.DELIVERED)) {
            return false;
        }

        VotingTally tally = votingServiceClient.getTally(debateId);
        if (!"FINALIZED".equals(tally.state()) || tally.result() == null) {
            return false;
        }
        if (tally.mediatorRatingClosesAt() == null) {
            throw new DebateDependencyException(
                    "Voting Service no devolvió el cierre de la ventana de calificación", null);
        }
        if (Instant.now().isBefore(tally.mediatorRatingClosesAt())) {
            return false;
        }

        VotingServiceClient.MediatorRatingSummary rating = votingServiceClient.getMediatorRating(debateId);
        if (rating == null || !debateId.equals(rating.debateId())
                || !java.util.Objects.equals(candidate.getMediatorSub(), rating.mediatorSub())
                || rating.ratingCount() < 0
                || rating.ratingSum() < 0
                || rating.ratingSum() > rating.ratingCount() * 5
                || rating.mqPointsSum() < rating.ratingCount() * -35
                || rating.mqPointsSum() > rating.ratingCount() * 35
                || (rating.ratingCount() > 0 && (rating.averageRating() == null
                    || rating.averageRating().compareTo(java.math.BigDecimal.ZERO) < 0
                    || rating.averageRating().compareTo(java.math.BigDecimal.valueOf(5)) > 0))) {
            throw new DebateDependencyException("Voting Service devolvió una calificación inválida", null);
        }
        if (outboxRepository.existsByAggregateIdAndEventType(debateId, RESULT_EVENT_TYPE)) {
            return false;
        }
        Integer mqDelta = candidate.isRanked()
                ? calculateMediatorMqDelta(candidate, debateId, rating) : null;
        return Boolean.TRUE.equals(transactions.execute(status -> persistResult(debateId, tally, mqDelta)));
    }

    private int calculateMediatorMqDelta(
            Debate debate, UUID debateId, VotingServiceClient.MediatorRatingSummary rating) {
        List<DebateParticipant> debaters = participantRepository
                .findByDebateIdAndResultEligibleTrueOrderByQueuePositionAsc(debateId);
        if (debaters.size() < 2) {
            throw new DebateDomainException("El debate no tiene suficientes debatientes aceptados");
        }
        int minimumDq = Integer.MAX_VALUE;
        int maximumDq = Integer.MIN_VALUE;
        for (DebateParticipant debater : debaters) {
            int dq = eligibilityClient.getDqPoints(debater.getUserSub(), debate.getCategory().getId());
            minimumDq = Math.min(minimumDq, dq);
            maximumDq = Math.max(maximumDq, dq);
        }
        int ratingContribution = BigDecimal.valueOf(rating.mqPointsSum())
                .divide(BigDecimal.valueOf(debaters.size()), 0, RoundingMode.HALF_UP)
                .intValueExact();
        return Math.addExact(ratingContribution, maximumDq - minimumDq);
    }

    private boolean persistResult(UUID debateId, VotingTally tally, Integer mqDelta) {
        Debate debate = debateRepository.findByIdForUpdate(debateId)
                .orElseThrow(() -> new DebateNotFoundException("No existe el debate solicitado"));
        if (debate.getState() != DebateStatus.VOTACION
                || outboxRepository.existsByAggregateIdAndEventType(debateId, RESULT_EVENT_TYPE)) {
            return false;
        }

        List<Participant> participants = participantRepository
                .findByDebateIdAndResultEligibleTrueOrderByQueuePositionAsc(debateId)
                .stream()
                .map(participant -> tally.result().entries().stream()
                        .filter(entry -> entry.targetUserSub().equals(participant.getUserSub()))
                        .findFirst()
                        .map(entry -> new Participant(participant.getUserSub(), entry.placement()))
                        .orElseThrow(() -> new DebateDomainException(
                                "El resultado de votación no incluye a todos los debatientes")))
                .toList();
        if (participants.size() < 2) {
            throw new DebateDomainException("El debate no tiene suficientes debatientes aceptados");
        }

        DebateResult payload = new DebateResult(
                debate.getCategory().getId(),
                !debate.isRanked(),
                participants.stream().map(Participant::placement).distinct().count() == 1,
                participants,
                debate.getMediatorSub(),
                mqDelta);
        try {
            String json = objectMapper.writeValueAsString(payload);
            outboxRepository.save(new DebateOutboxEvent(
                    debateId, RESULT_EVENT_TYPE, json, Instant.now()));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("No se pudo serializar el resultado del debate", exception);
        }
        return true;
    }

}
