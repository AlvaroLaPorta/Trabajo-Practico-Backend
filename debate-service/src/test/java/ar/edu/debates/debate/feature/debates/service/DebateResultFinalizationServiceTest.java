package ar.edu.debates.debate.feature.debates.service;

import ar.edu.debates.common.api.DebateResult;
import ar.edu.debates.debate.feature.categories.domain.Category;
import ar.edu.debates.common.api.CreatorRole;
import ar.edu.debates.debate.feature.debates.domain.DebateParticipant;
import ar.edu.debates.common.api.DebateStatus;
import ar.edu.debates.debate.feature.debates.repository.DebateParticipantRepository;
import ar.edu.debates.debate.feature.debates.repository.DebateRepository;
import ar.edu.debates.debate.feature.outbox.domain.DebateOutboxEvent;
import ar.edu.debates.debate.feature.outbox.domain.OutboxStatus;
import ar.edu.debates.debate.feature.outbox.repository.DebateOutboxEventRepository;
import ar.edu.debates.debate.feature.outbox.service.VotingWithdrawalOutbox;
import ar.edu.debates.debate.feature.places.domain.Place;
import ar.edu.debates.debate.integration.voting.VotingServiceClient;
import ar.edu.debates.common.api.VotingTally;
import ar.edu.debates.debate.feature.mediators.port.out.MediatorEligibilityPort;

import ar.edu.debates.debate.feature.debates.domain.Debate;



import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DebateResultFinalizationServiceTest {
    @Test
    void doesNotRequestTallyWhileAVotingWithdrawalIsUndelivered() {
        UUID id = UUID.randomUUID();
        var debate = mock(Debate.class);
        var debates = mock(DebateRepository.class);
        var outbox = mock(DebateOutboxEventRepository.class);
        var voting = mock(VotingServiceClient.class);
        when(debate.getState()).thenReturn(DebateStatus.VOTACION);
        when(debates.findById(id)).thenReturn(Optional.of(debate));
        when(outbox.existsByAggregateIdAndEventTypeAndStatusNot(id, VotingWithdrawalOutbox.WITHDRAW, OutboxStatus.DELIVERED))
                .thenReturn(true);
        var service = new DebateResultFinalizationService(debates, mock(DebateParticipantRepository.class),
                outbox, voting, mock(MediatorEligibilityPort.class), new ObjectMapper(),
                mock(PlatformTransactionManager.class));
        assertFalse(service.enqueueFinalizedResult(id));
        verifyNoInteractions(voting);
    }

    @ParameterizedTest
    @CsvSource({"2, 7, 3.50, 30, 35", "200, 699, 3.50, 3000, 1520", "0, 0, , 0, 20"})
    void savesRoundedMediatorRatingInTheIdempotentResultEvent(
            long count, long sum, String average, long mqPointsSum, Integer expected) throws Exception {
        UUID id = UUID.randomUUID();
        var category = new Category("name", "description");
        ReflectionTestUtils.setField(category, "id", 12L);
        var debate = new Debate("title", "description", category,
                new Place("id", "place", "address", BigDecimal.ZERO, BigDecimal.ZERO),
                "creator", CreatorRole.DEBATTER, true, Instant.now().plusSeconds(60), null);
        debate.claimMediator("mediator", Instant.now());
        debate.setState(DebateStatus.VOTACION);
        var debates = mock(DebateRepository.class);
        var participants = mock(DebateParticipantRepository.class);
        var outbox = mock(DebateOutboxEventRepository.class);
        var voting = mock(VotingServiceClient.class);
        var eligibility = mock(MediatorEligibilityPort.class);
        var manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(debates.findById(id)).thenReturn(Optional.of(debate));
        when(debates.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        when(participants.findByDebateIdAndResultEligibleTrueOrderByQueuePositionAsc(eq(id)))
                .thenReturn(List.of(new DebateParticipant(debate, "a", 0), new DebateParticipant(debate, "b", 1)));
        when(eligibility.getDqPoints("a", 12L)).thenReturn(100);
        when(eligibility.getDqPoints("b", 12L)).thenReturn(80);
        var entries = List.of(new VotingTally.Entry("a", 2, BigDecimal.ONE, 1),
                new VotingTally.Entry("b", 0, BigDecimal.ZERO, 2));
        when(voting.getTally(id)).thenReturn(new VotingTally("FINALIZED",
                new VotingTally.Result(id, "WIN", "a", Instant.now(), entries), null,
                Instant.EPOCH));
        when(voting.getMediatorRating(id)).thenReturn(new VotingServiceClient.MediatorRatingSummary(
                id, "mediator", count, average == null ? null : new BigDecimal(average), sum, mqPointsSum));
        var service = new DebateResultFinalizationService(debates, participants, outbox, voting,
                eligibility, new ObjectMapper(), manager);
        assertTrue(service.enqueueFinalizedResult(id));
        var event = org.mockito.ArgumentCaptor.forClass(DebateOutboxEvent.class);
        verify(outbox).save(event.capture());
        var result = new ObjectMapper().readValue(event.getValue().getPayload(), DebateResult.class);
        assertEquals(12L, result.categoryId());
        assertFalse(result.casual());
        assertFalse(result.draw());
        assertEquals(List.of(new DebateResult.Participant("a", 1), new DebateResult.Participant("b", 2)),
                result.participants());
        assertEquals("mediator", result.mediatorSub());
        assertEquals(expected, result.mediatorMqDelta());
    }

    @Test
    void obtainsTallyOutsideTransactionAndRechecksForAnExistingEventUnderLock() {
        UUID id = UUID.randomUUID();
        var debate = new Debate("title", "description", new Category("name", "description"),
                new Place("id", "place", "address", BigDecimal.ZERO, BigDecimal.ZERO),
                "creator", CreatorRole.DEBATTER, true, Instant.now().plusSeconds(60), null);
        ReflectionTestUtils.setField(debate, "id", id);
        debate.setState(DebateStatus.VOTACION);
        debate.claimMediator("mediator", Instant.now());
        var debates = mock(DebateRepository.class);
        var participants = mock(DebateParticipantRepository.class);
        var outbox = mock(DebateOutboxEventRepository.class);
        var voting = mock(VotingServiceClient.class);
        var manager = mock(PlatformTransactionManager.class);
        var inTransaction = new AtomicBoolean();
        when(manager.getTransaction(any())).thenAnswer(invocation -> {
            inTransaction.set(true);
            return new SimpleTransactionStatus();
        });
        doAnswer(invocation -> { inTransaction.set(false); return null; }).when(manager).commit(any());
        when(debates.findById(id)).thenReturn(Optional.of(debate));
        when(debates.findByIdForUpdate(id)).thenAnswer(invocation -> {
            assertTrue(inTransaction.get());
            return Optional.of(debate);
        });
        when(outbox.existsByAggregateIdAndEventType(id, "DEBATE_RESULT")).thenReturn(false, true);
        when(voting.getTally(id)).thenAnswer(invocation -> {
            assertFalse(inTransaction.get());
            return new VotingTally("FINALIZED",
                    new VotingTally.Result(id, "DRAW", null, Instant.now(), List.of()), null,
                    Instant.EPOCH);
        });
        when(voting.getMediatorRating(id)).thenReturn(
                new VotingServiceClient.MediatorRatingSummary(id, "mediator", 0, null, 0, 0));

        var service = new DebateResultFinalizationService(debates, participants, outbox, voting,
                mock(MediatorEligibilityPort.class), new ObjectMapper(), manager);
        assertFalse(service.enqueueFinalizedResult(id));
        verify(outbox, never()).save(any());
    }

    @Test
    void waitsUntilTheMediatorRatingWindowClosesBeforeCreatingTheResultEvent() {
        UUID id = UUID.randomUUID();
        var debate = new Debate("title", "description", new Category("name", "description"),
                new Place("id", "place", "address", BigDecimal.ZERO, BigDecimal.ZERO),
                "creator", CreatorRole.DEBATTER, true, Instant.now().plusSeconds(60), null);
        ReflectionTestUtils.setField(debate, "id", id);
        debate.setState(DebateStatus.VOTACION);
        debate.claimMediator("mediator", Instant.now());
        var debates = mock(DebateRepository.class);
        var outbox = mock(DebateOutboxEventRepository.class);
        var voting = mock(VotingServiceClient.class);
        when(debates.findById(id)).thenReturn(Optional.of(debate));
        when(outbox.existsByAggregateIdAndEventType(id, "DEBATE_RESULT")).thenReturn(false);
        Instant closesAt = Instant.now().plusSeconds(60);
        when(voting.getTally(id)).thenReturn(new VotingTally("FINALIZED",
                new VotingTally.Result(id, "DRAW", null, Instant.now(), List.of()), null,
                closesAt));

        var service = new DebateResultFinalizationService(debates,
                mock(DebateParticipantRepository.class), outbox, voting,
                mock(MediatorEligibilityPort.class), new ObjectMapper(),
                mock(PlatformTransactionManager.class));

        assertFalse(service.enqueueFinalizedResult(id));
        verify(voting, never()).getMediatorRating(id);
        verify(outbox, never()).save(any());
    }
}
