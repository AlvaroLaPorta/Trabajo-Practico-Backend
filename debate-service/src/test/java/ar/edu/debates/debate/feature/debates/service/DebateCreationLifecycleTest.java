package ar.edu.debates.debate.feature.debates.service;

import ar.edu.debates.debate.feature.categories.domain.Category;
import ar.edu.debates.debate.feature.categories.repository.CategoryRepository;
import ar.edu.debates.debate.feature.debates.domain.Debate;
import ar.edu.debates.common.api.DebateFormat;
import ar.edu.debates.common.api.DebateStatus;
import ar.edu.debates.debate.feature.debates.repository.DebateParticipantRepository;
import ar.edu.debates.debate.feature.debates.repository.DebateRepository;
import ar.edu.debates.debate.feature.mediators.domain.MediatorAvailability;
import ar.edu.debates.debate.feature.mediators.port.out.MediatorEligibilityPort;
import ar.edu.debates.debate.feature.mediators.repository.MediatorAvailabilityRepository;
import ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher;
import ar.edu.debates.debate.feature.places.repository.PlaceRepository;
import ar.edu.debates.debate.integration.voting.VotingServiceClient;
import ar.edu.debates.debate.feature.outbox.service.VotingWithdrawalOutbox;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DebateCreationLifecycleTest {
    @Test
    void creationReturnsSolicitadoAndTheJobAssignsAnEligibleMediatorAfterAnEarlyJoin() {
        Instant now = Instant.now();
        Instant start = now.plusSeconds(7200);
        Instant end = start.plusSeconds(3600);
        UUID id = UUID.randomUUID();
        var debates = mock(DebateRepository.class);
        var participants = mock(DebateParticipantRepository.class);
        var categories = mock(CategoryRepository.class);
        var eligible = mock(MediatorEligibilityPort.class);
        var availability = mock(MediatorAvailabilityRepository.class);
        Category category = new Category("Category", "Description");
        ReflectionTestUtils.setField(category, "id", 1L);
        when(categories.findById(1L)).thenReturn(Optional.of(category));
        when(debates.save(any(Debate.class))).thenAnswer(invocation -> {
            Debate saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", id);
            return saved;
        });
        var service = new DebateParticipationService(debates, participants, categories, mock(PlaceRepository.class),
                eligible, availability, mock(VotingServiceClient.class), mock(OffenseOutboxPublisher.class), mock(VotingWithdrawalOutbox.class));
        Debate created = service.createDebate(new CreateDebateCommand("Title", null, 1L, null,
                "creator", false, start, end, DebateFormat.VIRTUAL, "https://example.org/room"));

        assertEquals(DebateStatus.SOLICITADO, created.getState());
        assertNull(created.getMediatorSub());
        verifyNoInteractions(availability);

        when(debates.findByIdForUpdate(id)).thenReturn(Optional.of(created));
        service.joinDebate(id, "second-debater");
        assertEquals(DebateStatus.SOLICITADO, created.getState());

        when(debates.findAllByStateAndScheduledStartAfter(eq(DebateStatus.SOLICITADO), any()))
                .thenReturn(List.of(created));
        when(availability.findAllByActiveTrueAndAvailableFromLessThanEqualAndAvailableUntilGreaterThanEqualOrderByMediatorSubAsc(start, end))
                .thenReturn(List.of(new MediatorAvailability("mediator", now, end)));
        when(eligible.eligibleMediatorSubs(1L, List.of("mediator"), false, 0))
                .thenReturn(List.of("mediator"));
        assertEquals(1, service.assignWaitingMediators(now));
        assertEquals("mediator", created.getMediatorSub());
        assertEquals(DebateStatus.ACEPTANDO, created.getState());
    }
}
