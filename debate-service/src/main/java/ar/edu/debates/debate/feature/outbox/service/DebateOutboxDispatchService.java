package ar.edu.debates.debate.feature.outbox.service;

import ar.edu.debates.debate.feature.debates.service.DebateStateService;
import ar.edu.debates.debate.integration.users.UserResultClient;
import ar.edu.debates.debate.integration.voting.VotingServiceClient;
import ar.edu.debates.debate.shared.exception.DebateDependencyException;

import ar.edu.debates.common.outbox.AbstractOutboxDispatcher;
import ar.edu.debates.debate.feature.outbox.domain.DebateOutboxEvent;
import ar.edu.debates.debate.feature.outbox.domain.OutboxStatus;
import ar.edu.debates.debate.feature.outbox.repository.DebateOutboxEventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class DebateOutboxDispatchService extends AbstractOutboxDispatcher<DebateOutboxDispatchService.PendingEvent> {
    private static final int BATCH_SIZE = 25;

    private final DebateOutboxEventRepository outboxRepository;
    private final UserResultClient userResultClient;
    private final DebateStateService debateStateService;
    private final VotingServiceClient votingClient;
    private final ObjectMapper objectMapper;

    public DebateOutboxDispatchService(DebateOutboxEventRepository outboxRepository,
                                       UserResultClient userResultClient,
                                       DebateStateService debateStateService,
                                       VotingServiceClient votingClient,
                                       ObjectMapper objectMapper,
                                       PlatformTransactionManager transactionManager) {
        super(transactionManager);
        this.outboxRepository = outboxRepository;
        this.userResultClient = userResultClient;
        this.debateStateService = debateStateService;
        this.votingClient = votingClient;
        this.objectMapper = objectMapper;
    }

    @Override
    protected List<PendingEvent> fetchPending(Instant now) {
        return transactions.execute(status -> outboxRepository
                .findByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAscCreatedAtAscIdAsc(
                        OutboxStatus.PENDING, now, PageRequest.of(0, BATCH_SIZE))
                .stream().map(PendingEvent::from).toList());
    }

    @Override
    protected void attempt(PendingEvent event, Instant now) {
        try {
            var payload = objectMapper.readTree(event.payload());
            if (blocked(event, payload)) {
                updateEvent(event, current -> current.postpone(now.plusSeconds(30)));
                return;
            }
            switch (event.eventType()) {
                case OffenseOutboxPublisher.EVENT_TYPE -> userResultClient.applyOffense(payload);
                case "DEBATE_RESULT" -> userResultClient.applyResult(event.aggregateId(), payload);
                case VotingWithdrawalOutbox.WITHDRAW ->
                        votingClient.withdrawDebater(event.aggregateId(), payload.path("userSub").asText());
                case VotingWithdrawalOutbox.CANCEL -> votingClient.cancelActiveDebate(event.aggregateId());
                default -> throw new IllegalArgumentException("Tipo de evento outbox desconocido: " + event.eventType());
            }
            updateEvent(event, current -> {
                if ("DEBATE_RESULT".equals(event.eventType())) {
                    debateStateService.markResultApplied(current.getAggregateId());
                }
                current.markDelivered(Instant.now());
            });
        } catch (RestClientResponseException exception) {
            int status = exception.getStatusCode().value();
            boolean retry = !exception.getStatusCode().is4xxClientError()
                    || status == 401 || status == 403 || status == 408 || status == 409
                    || status == 425 || status == 429;
            recordError(event, exception, retry, Instant.now());
        } catch (RestClientException | OAuth2AuthorizationException | DebateDependencyException exception) {
            recordError(event, exception, true, Instant.now());
        } catch (JsonProcessingException | IllegalArgumentException | DateTimeParseException exception) {
            recordError(event, exception, false, Instant.now());
        }
    }

    private boolean blocked(PendingEvent event, JsonNode payload) {
        if (OffenseOutboxPublisher.EVENT_TYPE.equals(event.eventType())) {
            Instant.parse(payload.path("occurredAt").asText());
            return Boolean.TRUE.equals(transactions.execute(status ->
                    outboxRepository.existsEarlierUndeliveredOffense(event.id())));
        }
        if (!"DEBATE_RESULT".equals(event.eventType()) || payload.path("casual").asBoolean(true)) return false;
        List<String> subs = new ArrayList<>();
        payload.path("participants").forEach(participant -> subs.add(participant.path("userSub").asText()));
        if (payload.hasNonNull("mediatorMqDelta")) subs.add(payload.path("mediatorSub").asText());
        return !subs.isEmpty() && Boolean.TRUE.equals(transactions.execute(status -> outboxRepository
                .existsEarlierReputationEvent(event.id(), event.aggregateId(), event.createdAt(), subs)));
    }

    private void recordError(PendingEvent event, Exception exception, boolean retry, Instant now) {
        updateEvent(event, current -> {
            if (retry) {
                current.recordFailure(describe(exception),
                        now.plusSeconds(backoffSeconds(current.getAttempts() + 1)));
            } else {
                current.markFailed(describe(exception));
            }
        });
    }

    private void updateEvent(PendingEvent event, java.util.function.Consumer<DebateOutboxEvent> update) {
        transactions.executeWithoutResult(status -> outboxRepository.findByIdForUpdate(event.id())
                .filter(current -> current.getStatus() == OutboxStatus.PENDING
                        && current.getVersion() == event.version())
                .ifPresent(update));
    }

    private static String describe(Exception exception) {
        String message = exception.getMessage();
        if (message == null || message.isBlank()) {
            message = exception.getClass().getSimpleName();
        }
        return message.substring(0, Math.min(message.length(), 1000));
    }

    record PendingEvent(UUID id, UUID aggregateId, String eventType, String payload,
                        Instant createdAt, long version) {
        static PendingEvent from(DebateOutboxEvent event) {
            return new PendingEvent(event.getId(), event.getAggregateId(), event.getEventType(), event.getPayload(),
                    event.getCreatedAt(), event.getVersion());
        }
    }
}
