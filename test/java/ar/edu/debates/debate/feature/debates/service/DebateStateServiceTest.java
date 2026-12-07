package ar.edu.debates.debate.feature.debates.service;

import ar.edu.debates.debate.integration.voting.VotingServiceClient;
import ar.edu.debates.debate.shared.exception.DebateDependencyException;
import ar.edu.debates.debate.shared.exception.DebateConflictException;

import ar.edu.debates.debate.feature.categories.domain.Category;
import ar.edu.debates.common.api.CreatorRole;
import ar.edu.debates.debate.feature.debates.domain.Debate;
import ar.edu.debates.common.api.DebateStatus;
import ar.edu.debates.debate.feature.debates.domain.ParticipantQueueStatus;
import ar.edu.debates.debate.feature.places.domain.Place;
import ar.edu.debates.debate.feature.debates.domain.DebateParticipant;
import ar.edu.debates.debate.feature.checkin.repository.CheckInRepository;
import ar.edu.debates.debate.feature.debates.repository.DebateParticipantRepository;
import ar.edu.debates.debate.feature.debates.repository.DebateRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

class DebateStateServiceTest {
    @Test
    @org.junit.jupiter.api.DisplayName("RN-MED-03: se cancela en T-20 si no hay mediador")
    void cancelsWithoutMediatorAtTwentyMinutes() {
        Instant start = Instant.parse("2026-11-18T15:00:00Z");
        Debate debate = newDebate(start);
        UUID id = UUID.randomUUID();
        var debates = mock(DebateRepository.class);
        when(debates.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        var service = new DebateStateService(debates, mock(DebateParticipantRepository.class),
                mock(CheckInRepository.class), mock(VotingServiceClient.class),
                mock(org.springframework.transaction.PlatformTransactionManager.class), mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class));
        assertFalse(service.cancelAtDeadlines(id, start.minusSeconds(1201)));
        assertTrue(service.cancelAtDeadlines(id, start.minusSeconds(1200)));
        assertEquals(DebateStatus.CANCELADO, debate.getState());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("RN-EST-07: al vencer la gracia continúa con dos presentes y mediador")
    void startsWithTwoPresentAtEndOfGrace() {
        Instant start = Instant.parse("2026-11-18T15:00:00Z");
        Debate debate = newDebate(start);
        debate.claimMediator("mediator", start.minusSeconds(3600));
        debate.setState(DebateStatus.PROGRAMADO);
        UUID id = UUID.randomUUID();
        var debates = mock(DebateRepository.class);
        var participants = mock(DebateParticipantRepository.class);
        var checkIns = mock(CheckInRepository.class);
        var voting = mock(VotingServiceClient.class);
        var a = new DebateParticipant(debate, "a", 0);
        var b = new DebateParticipant(debate, "b", 1);
        var absent = new DebateParticipant(debate, "absent", 2);
        a.accept(); b.accept(); absent.accept();
        declareStance(a); declareStance(b); declareStance(absent);
        when(debates.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        when(participants.countByDebateIdAndQueueStatus(id, ParticipantQueueStatus.ACCEPTED)).thenReturn(3L);
        when(participants.findByDebateIdAndQueueStatusOrderByQueuePositionAsc(eq(id), eq(ParticipantQueueStatus.ACCEPTED), any()))
                .thenReturn(List.of(a, b, absent));
        when(checkIns.existsByDebateIdAndUserSub(id, "a")).thenReturn(true);
        when(checkIns.existsByDebateIdAndUserSub(id, "b")).thenReturn(true);
        when(checkIns.existsByDebateIdAndUserSub(id, "mediator")).thenReturn(true);
        var offenses = mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class);
        var service = new DebateStateService(debates, participants, checkIns, voting,
                mock(org.springframework.transaction.PlatformTransactionManager.class), offenses);
        assertTrue(service.startAtScheduledTime(id, start.plusSeconds(300)));
        assertEquals(DebateStatus.EN_CURSO, debate.getState());
        assertEquals(ParticipantQueueStatus.WITHDRAWN, absent.getQueueStatus());
        verify(offenses).publish(eq(debate), eq("absent"), eq("DEBATER"), eq("ABSENCE"),
                eq(start.plusSeconds(300)), eq(List.of(a, b, absent)));
        verify(voting).synchronizeSnapshot(eq(id), any());
    }

    @Test
    void recordsAbsencesWhenTheSchedulerRunsAfterTheScheduledEnd() {
        Instant start = Instant.parse("2026-11-18T15:00:00Z");
        Debate debate = newDebate(start);
        debate.setScheduledEnd(start.plusSeconds(3600));
        debate.claimMediator("mediator", start.minusSeconds(3600));
        debate.setState(DebateStatus.PROGRAMADO);
        UUID id = UUID.randomUUID();
        var debates = mock(DebateRepository.class);
        var participants = mock(DebateParticipantRepository.class);
        var checkIns = mock(CheckInRepository.class);
        var voting = mock(VotingServiceClient.class);
        var offenses = mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class);
        var a = new DebateParticipant(debate, "a", 0);
        var b = new DebateParticipant(debate, "b", 1);
        a.accept(); b.accept();
        declareStance(a); declareStance(b);
        when(debates.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        when(participants.countByDebateIdAndQueueStatus(id, ParticipantQueueStatus.ACCEPTED)).thenReturn(2L);
        when(participants.findByDebateIdAndQueueStatusOrderByQueuePositionAsc(eq(id), eq(ParticipantQueueStatus.ACCEPTED), any()))
                .thenReturn(List.of(a, b));
        when(checkIns.existsByDebateIdAndUserSub(id, "a")).thenReturn(true);
        when(checkIns.existsByDebateIdAndUserSub(id, "mediator")).thenReturn(true);
        var service = new DebateStateService(debates, participants, checkIns, voting,
                mock(org.springframework.transaction.PlatformTransactionManager.class), offenses);

        assertTrue(service.startAtScheduledTime(id, start.plusSeconds(3700)));
        assertEquals(DebateStatus.CANCELADO, debate.getState());
        verify(offenses).publish(eq(debate), eq("b"), eq("DEBATER"), eq("ABSENCE"),
                eq(start.plusSeconds(300)), eq(List.of(a, b)));
        verify(voting).cancelSnapshot(id);
    }
    @Test
    void startsAfterDelayedJobWhenAllCheckInsWereRecorded() {
        Instant start = Instant.parse("2026-11-18T15:00:00Z");
        Debate debate = newDebate(start);
        debate.claimMediator("mediator", start.minusSeconds(3600));
        debate.setState(DebateStatus.PROGRAMADO);
        UUID id = UUID.randomUUID();
        var debates = mock(DebateRepository.class);
        var participants = mock(DebateParticipantRepository.class);
        var checkIns = mock(CheckInRepository.class);
        var voting = mock(VotingServiceClient.class);
        when(debates.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        when(participants.countByDebateIdAndQueueStatus(id, ParticipantQueueStatus.ACCEPTED)).thenReturn(2L);
        var a = new DebateParticipant(debate, "a", 0);
        var b = new DebateParticipant(debate, "b", 1);
        a.accept(); b.accept();
        declareStance(a); declareStance(b);
        when(participants.findByDebateIdAndQueueStatusOrderByQueuePositionAsc(eq(id), eq(ParticipantQueueStatus.ACCEPTED), any()))
                .thenReturn(List.of(a, b));
        when(checkIns.existsByDebateIdAndUserSub(eq(id), any())).thenReturn(true);
        var service = new DebateStateService(debates, participants, checkIns, voting,
                mock(org.springframework.transaction.PlatformTransactionManager.class), mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class));
        assertTrue(service.startAtScheduledTime(id, start.plusSeconds(1000)));
        assertEquals(DebateStatus.EN_CURSO, debate.getState());
        org.mockito.Mockito.verify(voting, org.mockito.Mockito.never()).cancelSnapshot(id);
    }

    @Test
    void cancelsProgrammedDebateWhenCheckInGraceExpires() {
        Instant start = Instant.parse("2026-11-18T15:00:00Z");
        Debate debate = newDebate(start);
        debate.claimMediator("mediator", start.minusSeconds(3600));
        debate.setState(DebateStatus.PROGRAMADO);
        UUID id = UUID.randomUUID();
        var debates = mock(DebateRepository.class);
        var participants = mock(DebateParticipantRepository.class);
        var voting = mock(VotingServiceClient.class);
        when(debates.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        when(participants.countByDebateIdAndQueueStatus(id, ParticipantQueueStatus.ACCEPTED)).thenReturn(2L);
        var service = new DebateStateService(debates, participants, mock(CheckInRepository.class), voting,
                mock(org.springframework.transaction.PlatformTransactionManager.class), mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class));
        assertTrue(service.startAtScheduledTime(id, start.plusSeconds(15 * 60)));
        assertEquals(DebateStatus.CANCELADO, debate.getState());
        verify(voting).cancelSnapshot(id);
    }

    @Test
    void closesDiscussionAtScheduledEndButNotBefore() {
        Instant start = Instant.parse("2026-11-18T15:00:00Z");
        Debate debate = newDebate(start);
        debate.setScheduledEnd(start.plusSeconds(3600));
        debate.claimMediator("mediator", start.minusSeconds(60));
        debate.setState(DebateStatus.EN_CURSO);
        UUID id = UUID.randomUUID();
        var debates = mock(DebateRepository.class);
        when(debates.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        when(debates.findById(id)).thenReturn(Optional.of(debate));
        var voting = mock(VotingServiceClient.class);
        var service = new DebateStateService(debates, mock(DebateParticipantRepository.class),
                mock(CheckInRepository.class), voting,
                mock(org.springframework.transaction.PlatformTransactionManager.class), mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class));
        service.assertMediatorCanOpenVotingSession(id, "mediator");
        assertFalse(service.closeAtScheduledEnd(id, start.plusSeconds(3599)));
        assertTrue(service.closeAtScheduledEnd(id, start.plusSeconds(3600)));
        assertEquals(DebateStatus.VOTACION, debate.getState());
        verify(voting).closeRegularSessions(id);
        assertThrows(DebateConflictException.class,
                () -> service.assertMediatorCanOpenVotingSession(id, "mediator"));
    }

    @Test
    void extendsDurationAfterScheduledEndWhenNoOtherCommitmentOverlaps() {
        Instant start = Instant.now().minusSeconds(3600);
        Instant previousEnd = start.plusSeconds(1800);
        Debate debate = newDebate(start);
        debate.setScheduledEnd(previousEnd);
        debate.claimMediator("mediator", start.minusSeconds(60));
        debate.setState(DebateStatus.EN_CURSO);
        UUID id = UUID.randomUUID();
        var debates = mock(DebateRepository.class);
        var participants = mock(DebateParticipantRepository.class);
        var first = new DebateParticipant(debate, "first", 0);
        var second = new DebateParticipant(debate, "second", 1);
        first.accept(); second.accept();
        when(debates.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        when(participants.findByDebateIdAndQueueStatusOrderByQueuePositionAsc(
                eq(id), eq(ParticipantQueueStatus.ACCEPTED), any())).thenReturn(List.of(first, second));
        when(participants.existsUserCommitmentOverlapDuringExtension(any(), any(), any(), any())).thenReturn(false);
        when(debates.existsMediatorCommitmentOverlapDuringExtension(any(), any(), any(), any())).thenReturn(false);
        var service = new DebateStateService(debates, participants, mock(CheckInRepository.class),
                mock(VotingServiceClient.class), mock(org.springframework.transaction.PlatformTransactionManager.class),
                mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class));

        Instant extendedEnd = service.extendDuration(id, "mediator", 15);

        assertEquals(previousEnd.plusSeconds(15 * 60L), extendedEnd);
        assertEquals(extendedEnd, debate.getScheduledEnd());
    }

    @Test
    void rejectsDurationExtensionWhenAnAcceptedDebaterHasAnotherCommitment() {
        Instant start = Instant.now().minusSeconds(3600);
        Instant previousEnd = start.plusSeconds(1800);
        Debate debate = newDebate(start);
        debate.setScheduledEnd(previousEnd);
        debate.claimMediator("mediator", start.minusSeconds(60));
        debate.setState(DebateStatus.EN_CURSO);
        UUID id = UUID.randomUUID();
        var debates = mock(DebateRepository.class);
        var participants = mock(DebateParticipantRepository.class);
        var first = new DebateParticipant(debate, "first", 0);
        var second = new DebateParticipant(debate, "second", 1);
        first.accept(); second.accept();
        when(debates.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        when(participants.findByDebateIdAndQueueStatusOrderByQueuePositionAsc(
                eq(id), eq(ParticipantQueueStatus.ACCEPTED), any())).thenReturn(List.of(first, second));
        when(participants.existsUserCommitmentOverlapDuringExtension(eq(id), eq("first"), any(), any()))
                .thenReturn(true);
        var service = new DebateStateService(debates, participants, mock(CheckInRepository.class),
                mock(VotingServiceClient.class), mock(org.springframework.transaction.PlatformTransactionManager.class),
                mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class));

        assertThrows(DebateConflictException.class, () -> service.extendDuration(id, "mediator", 15));
        assertEquals(previousEnd, debate.getScheduledEnd());
    }
    @Test
    void programsDebateAtThirtyMinutesWhenMediatorAndQuorumArePresent() {
        Instant start = Instant.parse("2026-11-18T15:00:00Z");
        Debate debate = newDebate(start);
        debate.claimMediator("mediator", start.minusSeconds(3600));
        debate.setState(DebateStatus.ACEPTANDO);
        DebateRepository debates = mock(DebateRepository.class);
        DebateParticipantRepository participants = mock(DebateParticipantRepository.class);
        CheckInRepository checkIns = mock(CheckInRepository.class);
        VotingServiceClient votingService = mock(VotingServiceClient.class);

        UUID debateId = UUID.randomUUID();
        when(debates.findByIdForUpdate(debateId)).thenReturn(Optional.of(debate));
        when(participants.countByDebateIdAndQueueStatus(
                debateId, ParticipantQueueStatus.ACCEPTED)).thenReturn(2L);
        DebateParticipant first = new DebateParticipant(debate, "debater-1", 1);
        first.accept();
        DebateParticipant second = new DebateParticipant(debate, "debater-2", 2);
        second.accept();
        when(participants.findByDebateIdAndQueueStatusOrderByQueuePositionAsc(
                org.mockito.ArgumentMatchers.eq(debateId),
                org.mockito.ArgumentMatchers.eq(ParticipantQueueStatus.ACCEPTED),
                org.mockito.ArgumentMatchers.any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(java.util.List.of(first, second));

        DebateStateService service = new DebateStateService(debates, participants, checkIns, votingService,
                mock(org.springframework.transaction.PlatformTransactionManager.class), mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class));

        assertFalse(service.programDebate(debateId, start.minusSeconds(30 * 60L + 1)));
        assertEquals(DebateStatus.ACEPTANDO, debate.getState());
        assertTrue(service.programDebate(debateId, start.minusSeconds(30 * 60L)));
        assertEquals(DebateStatus.PROGRAMADO, debate.getState());
        verify(votingService).synchronizeSnapshot(
                org.mockito.ArgumentMatchers.eq(debateId),
                org.mockito.ArgumentMatchers.any(ar.edu.debates.common.api.DebateSnapshotRequest.class));
    }

    @Test
    void doesNotStartAnUnprogrammedDebateAtStartTime() {
        Instant start = Instant.parse("2026-11-18T15:00:00Z");
        Debate debate = newDebate(start);
        DebateRepository debates = mock(DebateRepository.class);
        DebateParticipantRepository participants = mock(DebateParticipantRepository.class);
        CheckInRepository checkIns = mock(CheckInRepository.class);
        VotingServiceClient votingService = mock(VotingServiceClient.class);
        UUID debateId = UUID.randomUUID();
        when(debates.findByIdForUpdate(debateId)).thenReturn(Optional.of(debate));
        when(participants.countByDebateIdAndQueueStatus(
                debateId, ParticipantQueueStatus.ACCEPTED)).thenReturn(2L);

        DebateStateService service = new DebateStateService(debates, participants, checkIns, votingService,
                mock(org.springframework.transaction.PlatformTransactionManager.class), mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class));

        assertFalse(service.startAtScheduledTime(debateId, start));
        assertEquals(DebateStatus.SOLICITADO, debate.getState());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("RN03: no se inicia antes de T ni sin asistencia verificada")
    void requiresScheduledTimeAndCheckInsBeforeStarting() {
        Instant start = Instant.parse("2026-11-18T15:00:00Z");
        Debate debate = newDebate(start);
        debate.claimMediator("mediator", start.minusSeconds(3600));
        debate.setState(DebateStatus.PROGRAMADO);
        UUID id = UUID.randomUUID();
        var debates = mock(DebateRepository.class);
        var participants = mock(DebateParticipantRepository.class);
        var checkIns = mock(CheckInRepository.class);
        when(debates.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        when(participants.countByDebateIdAndQueueStatus(id, ParticipantQueueStatus.ACCEPTED)).thenReturn(2L);
        var a = new DebateParticipant(debate, "a", 0);
        var b = new DebateParticipant(debate, "b", 1);
        a.accept(); b.accept();
        declareStance(a); declareStance(b);
        when(participants.findByDebateIdAndQueueStatusOrderByQueuePositionAsc(eq(id), eq(ParticipantQueueStatus.ACCEPTED), any()))
                .thenReturn(List.of(a, b));
        when(checkIns.existsByDebateIdAndUserSub(id, "a")).thenReturn(true);
        when(checkIns.existsByDebateIdAndUserSub(id, "mediator")).thenReturn(true);
        var service = new DebateStateService(debates, participants, checkIns, mock(VotingServiceClient.class),
                mock(org.springframework.transaction.PlatformTransactionManager.class), mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class));

        assertFalse(service.startAtScheduledTime(id, start.minusSeconds(1)));
        assertFalse(service.startAtScheduledTime(id, start));
        assertEquals(DebateStatus.PROGRAMADO, debate.getState());
        when(checkIns.existsByDebateIdAndUserSub(id, "b")).thenReturn(true);
        assertTrue(service.startAtScheduledTime(id, start));
        assertEquals(DebateStatus.EN_CURSO, debate.getState());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("RN-POS-03: remueve sin sanción a quien no declaró postura")
    void removesDebaterWithoutStanceBeforeStartingAndContinuesWithTwoOthers() {
        Instant start = Instant.parse("2026-11-18T15:00:00Z");
        Debate debate = newDebate(start);
        debate.claimMediator("mediator", start.minusSeconds(3600));
        debate.setState(DebateStatus.PROGRAMADO);
        UUID id = UUID.randomUUID();
        var debates = mock(DebateRepository.class);
        var participants = mock(DebateParticipantRepository.class);
        var checkIns = mock(CheckInRepository.class);
        var voting = mock(VotingServiceClient.class);
        var offenses = mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class);
        var a = new DebateParticipant(debate, "a", 0);
        var b = new DebateParticipant(debate, "b", 1);
        var missingStance = new DebateParticipant(debate, "missing-stance", 2);
        a.accept(); b.accept(); missingStance.accept();
        declareStance(a); declareStance(b);
        when(debates.findByIdForUpdate(id)).thenReturn(Optional.of(debate));
        when(participants.findByDebateIdAndQueueStatusOrderByQueuePositionAsc(
                eq(id), eq(ParticipantQueueStatus.ACCEPTED), any())).thenReturn(List.of(a, b, missingStance));
        when(checkIns.existsByDebateIdAndUserSub(id, "a")).thenReturn(true);
        when(checkIns.existsByDebateIdAndUserSub(id, "b")).thenReturn(true);
        when(checkIns.existsByDebateIdAndUserSub(id, "mediator")).thenReturn(true);
        var service = new DebateStateService(debates, participants, checkIns, voting,
                mock(org.springframework.transaction.PlatformTransactionManager.class), offenses);

        assertTrue(service.startAtScheduledTime(id, start));

        assertEquals(DebateStatus.EN_CURSO, debate.getState());
        assertEquals(ParticipantQueueStatus.WITHDRAWN, missingStance.getQueueStatus());
        verify(offenses, org.mockito.Mockito.never()).publish(any(), any(), any(), any(), any(), any());
        verify(voting).synchronizeSnapshot(eq(id), any());
    }

    @Test
    void aDependencyFailureDoesNotPreventAnotherDebateFromBeingProgrammed() {
        Instant start = Instant.parse("2026-11-18T15:00:00Z");
        Instant now = start.minusSeconds(60);
        Debate first = newDebate(start);
        Debate second = newDebate(start);
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        org.springframework.test.util.ReflectionTestUtils.setField(first, "id", firstId);
        org.springframework.test.util.ReflectionTestUtils.setField(second, "id", secondId);
        for (Debate debate : List.of(first, second)) {
            debate.claimMediator("mediator", now.minusSeconds(100));
            debate.setState(DebateStatus.ACEPTANDO);
        }
        var debates = mock(DebateRepository.class);
        var participants = mock(DebateParticipantRepository.class);
        var checkIns = mock(CheckInRepository.class);
        var voting = mock(VotingServiceClient.class);
        var manager = mock(org.springframework.transaction.PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenAnswer(invocation -> new org.springframework.transaction.support.SimpleTransactionStatus());
        when(debates.findAllByStateInAndScheduledStartLessThanEqualOrderByScheduledStartAsc(any(), any()))
                .thenReturn(List.of(first, second));
        when(debates.findByIdForUpdate(firstId)).thenReturn(Optional.of(first));
        when(debates.findByIdForUpdate(secondId)).thenReturn(Optional.of(second));
        when(participants.countByDebateIdAndQueueStatus(any(), eq(ParticipantQueueStatus.ACCEPTED))).thenReturn(2L);
        doThrow(new DebateDependencyException("Voting no disponible", null)).when(voting)
                .synchronizeSnapshot(eq(firstId), any());

        var service = new DebateStateService(debates, participants, checkIns, voting, manager, mock(ar.edu.debates.debate.feature.outbox.service.OffenseOutboxPublisher.class));
        assertEquals(1, service.processScheduledTransitions(now));
        assertEquals(DebateStatus.ACEPTANDO, first.getState());
        assertEquals(DebateStatus.PROGRAMADO, second.getState());
        verify(manager).rollback(any());
    }

    private static Debate newDebate(Instant scheduledStart) {
        Category category = new Category("Category", "Description");
        Place place = new Place("google-id", "Place", "Address",
                BigDecimal.ZERO, BigDecimal.ZERO);
        return new Debate("Title", "Description", category, place,
                "creator", CreatorRole.DEBATTER, true, scheduledStart, null);
    }

    private static void declareStance(DebateParticipant participant) {
        participant.setPosture("A distinct debate position");
    }
}
