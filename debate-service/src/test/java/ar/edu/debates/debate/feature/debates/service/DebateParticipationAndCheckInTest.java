package ar.edu.debates.debate.feature.debates.service;

import ar.edu.debates.debate.feature.categories.domain.Category;
import ar.edu.debates.debate.feature.categories.repository.CategoryRepository;
import ar.edu.debates.debate.feature.checkin.domain.CheckIn;
import ar.edu.debates.debate.feature.checkin.domain.CheckInMethod;
import ar.edu.debates.debate.feature.checkin.repository.CheckInRepository;
import ar.edu.debates.debate.feature.checkin.service.DebateCheckInService;
import ar.edu.debates.common.api.CreatorRole;
import ar.edu.debates.common.api.DebateStatus;
import ar.edu.debates.common.api.DebateFormat;
import ar.edu.debates.debate.feature.debates.repository.DebateParticipantRepository;
import ar.edu.debates.debate.feature.debates.repository.DebateRepository;
import ar.edu.debates.debate.feature.debates.domain.DebateParticipant;
import ar.edu.debates.debate.feature.debates.domain.ParticipantQueueStatus;
import ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher;
import ar.edu.debates.debate.feature.mediators.port.out.MediatorEligibilityPort;
import ar.edu.debates.debate.feature.places.domain.Place;
import ar.edu.debates.debate.feature.places.port.out.GooglePlacesPort;
import ar.edu.debates.debate.feature.places.service.PlaceService;
import ar.edu.debates.debate.integration.voting.VotingServiceClient;
import ar.edu.debates.debate.feature.outbox.service.VotingWithdrawalOutbox;
import ar.edu.debates.debate.shared.exception.DebateConflictException;
import ar.edu.debates.debate.shared.exception.DebateDependencyException;
import ar.edu.debates.debate.shared.exception.DebateDomainException;

import ar.edu.debates.debate.feature.debates.domain.Debate;
import ar.edu.debates.debate.feature.places.repository.PlaceRepository;



import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DebateParticipationAndCheckInTest {
    @Test
    void runningWithdrawalKeepsTheDebaterInResultsAndEnqueuesVotingUpdate() {
        UUID id = UUID.randomUUID();
        Debate debate = debate(Instant.now().minusSeconds(600));
        debate.setState(DebateStatus.EN_CURSO);
        var participant = new DebateParticipant(debate, "user", 1);
        participant.accept();
        var debates = mock(DebateRepository.class);
        var participants = mock(DebateParticipantRepository.class);
        var voting = mock(VotingServiceClient.class);
        var withdrawals = mock(VotingWithdrawalOutbox.class);
        var offenses = mock(OffenseOutboxPublisher.class);
        when(debates.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        when(participants.findByDebateIdAndUserSub(id, "user")).thenReturn(Optional.of(participant));
        when(participants.countByDebateIdAndQueueStatus(id, ParticipantQueueStatus.ACCEPTED)).thenReturn(2L);
        var service = new DebateParticipationService(debates, participants, mock(CategoryRepository.class),
                mock(PlaceRepository.class), mock(MediatorEligibilityPort.class),
                mock(ar.edu.debates.debate.feature.mediators.repository.MediatorAvailabilityRepository.class),
                voting, offenses, withdrawals);

        service.leaveDebate(id, "user");

        assertEquals(ParticipantQueueStatus.WITHDRAWN, participant.getQueueStatus());
        assertEquals(true, org.springframework.test.util.ReflectionTestUtils.getField(participant, "resultEligible"));
        assertEquals(DebateStatus.EN_CURSO, debate.getState());
        verify(offenses).publish(eq(debate), eq("user"), eq("DEBATER"), eq("AFTER_GRACE"), any(), any());
        verify(withdrawals).withdraw(eq(id), eq("user"), any());
        verifyNoInteractions(voting);
    }
    @Test
    void lateWithdrawalCreatesOffenseAndCancelsWhenQuorumIsLost() {
        UUID id = UUID.randomUUID();
        Debate debate = debate(Instant.now().plusSeconds(10 * 60));
        debate.setState(DebateStatus.PROGRAMADO);
        var participant = new ar.edu.debates.debate.feature.debates.domain.DebateParticipant(debate, "user", 1);
        participant.accept();
        var debates = mock(DebateRepository.class);
        var participants = mock(DebateParticipantRepository.class);
        var offenses = mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class);
        var voting = mock(VotingServiceClient.class);
        when(debates.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        when(participants.findByDebateIdAndUserSub(id, "user")).thenReturn(Optional.of(participant));
        when(participants.findByDebateIdAndQueueStatusOrderByQueuePositionAsc(eq(id), any(), any()))
                .thenReturn(List.of(participant));
        when(participants.countByDebateIdAndQueueStatus(eq(id), any())).thenReturn(1L);
        var service = new DebateParticipationService(debates, participants, mock(CategoryRepository.class),
                mock(PlaceRepository.class), mock(MediatorEligibilityPort.class),
                mock(ar.edu.debates.debate.feature.mediators.repository.MediatorAvailabilityRepository.class),
                voting, offenses, mock(VotingWithdrawalOutbox.class));

        service.leaveDebate(id, "user");

        verify(offenses).publish(eq(debate), eq("user"), eq("DEBATER"), eq("LATE_WITHDRAWAL"), any(), any());
        verify(voting).cancelSnapshot(id);
        assertEquals(DebateStatus.CANCELADO, debate.getState());
    }

    @Test
    void accountRestrictionForCreatorCancelsDebateWithoutPromotingWaitingUsers() {
        UUID id = UUID.randomUUID();
        Debate debate = debate(Instant.now().plusSeconds(3600));
        debate.setState(DebateStatus.ACEPTANDO);
        var creator = new ar.edu.debates.debate.feature.debates.domain.DebateParticipant(debate, "creator", 1);
        creator.accept();
        var debates = mock(DebateRepository.class);
        var participants = mock(DebateParticipantRepository.class);
        when(debates.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        when(participants.findByDebateIdAndUserSub(id, "creator")).thenReturn(Optional.of(creator));
        var service = new DebateParticipationService(debates, participants, mock(CategoryRepository.class),
                mock(PlaceRepository.class), mock(MediatorEligibilityPort.class),
                mock(ar.edu.debates.debate.feature.mediators.repository.MediatorAvailabilityRepository.class),
                mock(VotingServiceClient.class), mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class), mock(VotingWithdrawalOutbox.class));

        service.removeDueToAccountStatus(id, "creator", Instant.now());
        assertEquals(DebateStatus.CANCELADO, debate.getState());
        verify(participants, never()).findByDebateIdAndQueueStatusOrderByQueuePositionAsc(any(), any(), any());
    }

    @Test
    void staleAccountStatusEventDoesNotRemoveANewerParticipation() {
        UUID id = UUID.randomUUID();
        Debate debate = debate(Instant.now().plusSeconds(3600));
        debate.setState(DebateStatus.ACEPTANDO);
        var participant = new ar.edu.debates.debate.feature.debates.domain.DebateParticipant(debate, "user", 1);
        participant.accept();
        var debates = mock(DebateRepository.class);
        var participants = mock(DebateParticipantRepository.class);
        when(debates.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        when(participants.findByDebateIdAndUserSub(id, "user")).thenReturn(Optional.of(participant));
        var service = spy(new DebateParticipationService(debates, participants, mock(CategoryRepository.class),
                mock(PlaceRepository.class), mock(MediatorEligibilityPort.class),
                mock(ar.edu.debates.debate.feature.mediators.repository.MediatorAvailabilityRepository.class),
                mock(VotingServiceClient.class), mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class), mock(VotingWithdrawalOutbox.class)));

        service.removeDueToAccountStatus(id, "user", participant.getJoinedAt().minusSeconds(1));

        verify(service, never()).leaveDebate(any(), any());
        assertEquals(ar.edu.debates.debate.feature.debates.domain.ParticipantQueueStatus.ACCEPTED,
                participant.getQueueStatus());
    }

    @Test
    void repeatedAccountStatusEventIgnoresAlreadyRemovedParticipation() {
        UUID id = UUID.randomUUID();
        Debate debate = debate(Instant.now().plusSeconds(3600));
        debate.setState(DebateStatus.ACEPTANDO);
        var participant = new ar.edu.debates.debate.feature.debates.domain.DebateParticipant(debate, "user", 1);
        participant.setQueueStatus(ar.edu.debates.debate.feature.debates.domain.ParticipantQueueStatus.WITHDRAWN);
        var debates = mock(DebateRepository.class);
        var participants = mock(DebateParticipantRepository.class);
        when(debates.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        when(participants.findByDebateIdAndUserSub(id, "user")).thenReturn(Optional.of(participant));
        var service = spy(new DebateParticipationService(debates, participants, mock(CategoryRepository.class),
                mock(PlaceRepository.class), mock(MediatorEligibilityPort.class),
                mock(ar.edu.debates.debate.feature.mediators.repository.MediatorAvailabilityRepository.class),
                mock(VotingServiceClient.class), mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class), mock(VotingWithdrawalOutbox.class)));

        service.removeDueToAccountStatus(id, "user", Instant.now());

        verify(service, never()).leaveDebate(any(), any());
    }

    @Test
    void createsVirtualCasualDebateWithoutAPlace() {
        Instant start = Instant.now().plusSeconds(7200);
        var debates = mock(DebateRepository.class);
        var categories = mock(CategoryRepository.class);
        var places = mock(PlaceRepository.class);
        when(categories.findById(1L)).thenReturn(Optional.of(new Category("Category", "Description")));
        when(debates.save(any(Debate.class))).thenAnswer(invocation -> invocation.getArgument(0));
        var service = new DebateParticipationService(debates, mock(DebateParticipantRepository.class),
                categories, places, mock(MediatorEligibilityPort.class),
                mock(ar.edu.debates.debate.feature.mediators.repository.MediatorAvailabilityRepository.class),
                mock(VotingServiceClient.class), mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class), mock(VotingWithdrawalOutbox.class));

        Debate created = service.createDebate(new CreateDebateCommand("Title", null, 1L, null,
                "creator", false, start, start.plusSeconds(3600), DebateFormat.VIRTUAL, "https://example.org/room"));

        assertEquals(DebateFormat.VIRTUAL, created.getFormat());
        assertEquals("https://example.org/room", created.getMeetingUrl());
        assertNull(created.getPlace());
        verifyNoInteractions(places);
    }

    @Test
    void rejectsVirtualRankedDebatesAndInvalidOrConflictingLocations() {
        Instant start = Instant.now().plusSeconds(7200);
        var service = new DebateParticipationService(mock(DebateRepository.class), mock(DebateParticipantRepository.class),
                mock(CategoryRepository.class), mock(PlaceRepository.class), mock(MediatorEligibilityPort.class),
                mock(ar.edu.debates.debate.feature.mediators.repository.MediatorAvailabilityRepository.class),
                mock(VotingServiceClient.class), mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class), mock(VotingWithdrawalOutbox.class));
        assertThrows(DebateDomainException.class, () -> service.createDebate(new CreateDebateCommand(
                "Title", null, 1L, null, "creator", true, start, start.plusSeconds(3600),
                DebateFormat.VIRTUAL, "https://example.org/room")));
        assertThrows(DebateDomainException.class, () -> service.createDebate(new CreateDebateCommand(
                "Title", null, 1L, null, "creator", false, start, start.plusSeconds(3600),
                DebateFormat.VIRTUAL, "javascript:alert(1)")));
        assertThrows(DebateDomainException.class, () -> service.createDebate(new CreateDebateCommand(
                "Title", null, 1L, UUID.randomUUID(), "creator", false, start, start.plusSeconds(3600),
                DebateFormat.VIRTUAL, "https://example.org/room")));
    }

    @Test
    void virtualAttendanceIsRecordedManuallyByTheAssignedMediator() {
        UUID id = UUID.randomUUID();
        Debate debate = new Debate("Title", null, new Category("Category", null), null,
                "creator", CreatorRole.DEBATTER, false, Instant.now().plusSeconds(600),
                Instant.now().plusSeconds(4200), DebateFormat.VIRTUAL, "https://example.org/room");
        debate.setState(DebateStatus.PROGRAMADO);
        debate.claimMediator("mediator", Instant.now());
        var debates = mock(DebateRepository.class);
        var checkIns = mock(CheckInRepository.class);
        when(debates.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        when(checkIns.save(any(CheckIn.class))).thenAnswer(invocation -> invocation.getArgument(0));
        var service = new DebateCheckInService(debates, mock(DebateParticipantRepository.class), checkIns,
                mock(PlaceService.class));

        assertThrows(DebateDomainException.class, () -> service.recordGps(id, "mediator", BigDecimal.ZERO, BigDecimal.ZERO));
        assertThrows(DebateDomainException.class, () -> service.recordManual(id, "other", "mediator"));
        assertEquals(CheckInMethod.MANUAL, service.recordManual(id, "mediator", "mediator").getMethod());
    }

    @Test
    void doesNotQueueParticipantWhenEligibilityServiceFails() {
        UUID id = UUID.randomUUID();
        Debate debate = debate(Instant.now().plusSeconds(3600));
        var repository = mock(DebateRepository.class);
        var participants = mock(DebateParticipantRepository.class);
        var eligibility = mock(MediatorEligibilityPort.class);
        when(repository.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        doThrow(new DebateDependencyException("User Service no disponible", null)).when(eligibility)
                .assertDebaterEligible(anyString(), nullable(Long.class), anyBoolean());
        var service = new DebateParticipationService(repository, participants,
                mock(CategoryRepository.class), mock(PlaceRepository.class), eligibility,
                mock(ar.edu.debates.debate.feature.mediators.repository.MediatorAvailabilityRepository.class),
                mock(VotingServiceClient.class), mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class), mock(VotingWithdrawalOutbox.class));
        assertThrows(DebateDependencyException.class, () -> service.joinDebate(id, "user"));
        verify(participants, never()).save(any());
    }

    @Test
    void acceptsGpsCheckInForAssignedMediatorAtTheDebateLocation() {
        UUID id = UUID.randomUUID();
        Debate debate = debate(Instant.now().plusSeconds(600));
        debate.setState(DebateStatus.PROGRAMADO);
        debate.claimMediator("mediator", Instant.now());
        var repository = mock(DebateRepository.class);
        var checkIns = mock(CheckInRepository.class);
        when(repository.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        when(checkIns.save(any(CheckIn.class))).thenAnswer(invocation -> invocation.getArgument(0));
        var service = new DebateCheckInService(repository, mock(DebateParticipantRepository.class), checkIns,
                new PlaceService(mock(PlaceRepository.class), mock(GooglePlacesPort.class)));
        assertEquals(CheckInMethod.GPS, service.recordGps(id, "mediator", BigDecimal.ZERO, BigDecimal.ZERO).getMethod());
        verify(checkIns).save(any(CheckIn.class));
    }

    @Test
    void gpsCheckInUsesCurrentGoogleCoordinates() {
        UUID id = UUID.randomUUID();
        var place = Place.googlePlace("google-id");
        var debate = new Debate("Title", "Description", new Category("Category", "Description"),
                place, "creator", CreatorRole.DEBATTER, false, Instant.now().plusSeconds(600), null);
        debate.setState(DebateStatus.PROGRAMADO);
        debate.claimMediator("mediator", Instant.now());
        var repository = mock(DebateRepository.class);
        var checkIns = mock(CheckInRepository.class);
        var google = mock(GooglePlacesPort.class);
        when(repository.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        when(google.getPlace("google-id")).thenReturn(new GooglePlacesPort.PlaceDetails(
                "google-id", "Plaza", "Córdoba", new BigDecimal("-31.4"), new BigDecimal("-64.2"), List.of()));
        when(checkIns.save(any(CheckIn.class))).thenAnswer(invocation -> invocation.getArgument(0));
        var service = new DebateCheckInService(repository, mock(DebateParticipantRepository.class), checkIns,
                new PlaceService(mock(PlaceRepository.class), google));
        assertEquals(CheckInMethod.GPS, service.recordGps(id, "mediator",
                new BigDecimal("-31.4"), new BigDecimal("-64.2")).getMethod());
        assertThrows(DebateDomainException.class, () -> service.recordGps(id, "mediator",
                BigDecimal.ZERO, BigDecimal.ZERO));
        verify(checkIns, times(1)).save(any(CheckIn.class));
    }

    @Test
    void mediatorCannotReopenCancelledDebateByLeaving() {
        UUID id = UUID.randomUUID();
        Debate debate = debate(Instant.now().plusSeconds(600));
        debate.claimMediator("mediator", Instant.now());
        debate.setState(DebateStatus.CANCELADO);
        var repository = mock(DebateRepository.class);
        when(repository.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        var service = new DebateParticipationService(repository, mock(DebateParticipantRepository.class),
                mock(CategoryRepository.class), mock(PlaceRepository.class),
                mock(MediatorEligibilityPort.class),
                mock(ar.edu.debates.debate.feature.mediators.repository.MediatorAvailabilityRepository.class),
                mock(VotingServiceClient.class), mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class), mock(VotingWithdrawalOutbox.class));
        assertThrows(DebateConflictException.class, () -> service.leaveDebate(id, "mediator"));
        assertEquals(DebateStatus.CANCELADO, debate.getState());
        assertEquals("mediator", debate.getMediatorSub());
    }

    @Test
    void rejectsCheckInAfterDeadlineEvenBeforeLifecycleJobRuns() {
        UUID id = UUID.randomUUID();
        Debate debate = debate(Instant.now().minusSeconds(901));
        debate.setState(DebateStatus.PROGRAMADO);
        var repository = mock(DebateRepository.class);
        when(repository.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        var checkIns = mock(CheckInRepository.class);
        var service = new DebateCheckInService(repository, mock(DebateParticipantRepository.class), checkIns,
                new PlaceService(mock(PlaceRepository.class), mock(GooglePlacesPort.class)));
        assertThrows(DebateConflictException.class,
                () -> service.recordGps(id, "user", BigDecimal.ZERO, BigDecimal.ZERO));
        verifyNoInteractions(checkIns);
    }

    private static Debate debate(Instant start) {
        return new Debate("Title", "Description", new Category("Category", "Description"),
                new Place("google-id", "Place", "Address", BigDecimal.ZERO, BigDecimal.ZERO),
                "creator", CreatorRole.DEBATTER, false, start, null);
    }
}
