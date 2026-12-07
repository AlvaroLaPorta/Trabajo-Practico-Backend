package ar.edu.debates.user.feature.offenses;

import ar.edu.debates.user.feature.offenses.domain.Offense;
import ar.edu.debates.common.api.DebateOffense;
import ar.edu.debates.user.feature.offenses.repository.OffenseRepository;
import ar.edu.debates.user.feature.offenses.service.OffenseService;
import ar.edu.debates.common.api.AccountStatus;
import ar.edu.debates.user.feature.profile.domain.UserProfile;
import ar.edu.debates.user.feature.profile.repository.UserProfileRepository;
import ar.edu.debates.user.feature.profile.service.UserProfileService;
import ar.edu.debates.user.feature.scoring.domain.UserCategoryScore;
import ar.edu.debates.user.feature.scoring.domain.UserScoreHistory;
import ar.edu.debates.user.feature.scoring.repository.UserCategoryScoreRepository;
import ar.edu.debates.user.feature.scoring.repository.UserScoreHistoryRepository;
import ar.edu.debates.user.shared.exception.ResultConflictException;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OffenseServiceTest {
    private final OffenseRepository offenses = mock(OffenseRepository.class);
    private final UserProfileRepository users = mock(UserProfileRepository.class);
    private final UserCategoryScoreRepository scores = mock(UserCategoryScoreRepository.class);
    private final UserScoreHistoryRepository history = mock(UserScoreHistoryRepository.class);
    private final UserProfileService profiles = mock(UserProfileService.class);
    private final UserProfile user = new UserProfile("a", "a", "a@example.org");
    private final UserCategoryScore score = new UserCategoryScore(user, 1L);
    private final OffenseService service = new OffenseService(offenses, users, scores, history, profiles);

    OffenseServiceTest() {
        for (String sub : List.of("a", "b", "c", "d")) {
            when(users.findByKeycloakSubForUpdate(sub)).thenReturn(Optional.of(
                    sub.equals("a") ? user : new UserProfile(sub, sub, sub + "@example.org")));
        }
    }

    @Test
    void lateWithdrawalUsesScoreAtOccurrenceRatherThanCurrentScore() {
        Instant at = Instant.now().minusSeconds(120).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        var request = new DebateOffense(UUID.randomUUID(), "a", 1L, "DEBATER", "LATE_WITHDRAWAL",
                true, at, List.of("a", "b"));
        when(users.findByKeycloakSubForUpdate("a")).thenReturn(Optional.of(user));
        score.setDqPoints(100);
        when(scores.findByUserKeycloakSubAndCategoryId("a", 1L)).thenReturn(Optional.of(score));
        var oldA = new UserCategoryScore(user, 1L);
        var oldB = new UserCategoryScore(new UserProfile("b", "b", "b@example.org"), 1L);
        when(history.findFirstByUserSubAndCategoryIdAndRecordedAtLessThanEqualOrderByRecordedAtDescIdDesc("a", 1L, at))
                .thenReturn(Optional.of(new UserScoreHistory(oldA, at.minusSeconds(1))));
        when(history.findFirstByUserSubAndCategoryIdAndRecordedAtLessThanEqualOrderByRecordedAtDescIdDesc("b", 1L, at))
                .thenReturn(Optional.of(new UserScoreHistory(oldB, at.minusSeconds(1))));

        assertTrue(service.apply(request));
        assertEquals(87, score.getDqPoints());
        verifyNoInteractions(profiles);
    }

    @Test
    void mediatorPenaltyUsesHistoricalDifferenceBetweenDebaters() {
        Instant at = Instant.now().minusSeconds(120).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        var request = new DebateOffense(UUID.randomUUID(), "a", 1L, "MEDIATOR", "ABSENCE",
                true, at, List.of("b", "c"));
        when(users.findByKeycloakSubForUpdate("a")).thenReturn(Optional.of(user));
        score.setMqPoints(10);
        when(scores.findByUserKeycloakSubAndCategoryId("a", 1L)).thenReturn(Optional.of(score));
        var b = new UserCategoryScore(new UserProfile("b", "b", "b@example.org"), 1L);
        var c = new UserCategoryScore(new UserProfile("c", "c", "c@example.org"), 1L);
        b.setDqPoints(100);
        c.setDqPoints(80);
        when(history.findFirstByUserSubAndCategoryIdAndRecordedAtLessThanEqualOrderByRecordedAtDescIdDesc("b", 1L, at))
                .thenReturn(Optional.of(new UserScoreHistory(b, at.minusSeconds(1))));
        when(history.findFirstByUserSubAndCategoryIdAndRecordedAtLessThanEqualOrderByRecordedAtDescIdDesc("c", 1L, at))
                .thenReturn(Optional.of(new UserScoreHistory(c, at.minusSeconds(1))));

        assertTrue(service.apply(request));
        assertEquals(0, score.getMqPoints());
        assertEquals(10, score.getPendingMqPenalty());
    }

    @Test
    void threeAndFourDebaterPenaltiesAccumulateAndArePaidByLaterGains() {
        Instant at = Instant.now().truncatedTo(ChronoUnit.SECONDS).minusSeconds(120);
        when(scores.findByUserKeycloakSubAndCategoryId("a", 1L)).thenReturn(Optional.of(score));
        score.setDqPoints(5);
        assertTrue(service.apply(new DebateOffense(UUID.randomUUID(), "a", 1L, "DEBATER",
                "LATE_WITHDRAWAL", true, at, List.of("a", "b", "c"))));
        assertEquals(0, score.getDqPoints());
        assertEquals(5, score.getPendingDqPenalty()); // 0.5 × 20
        assertTrue(service.apply(new DebateOffense(UUID.randomUUID(), "a", 1L, "DEBATER",
                "AFTER_GRACE", true, at.plusSeconds(60), List.of("a", "b", "c", "d"))));
        assertEquals(30, score.getPendingDqPenalty()); // prior 5 + 25
        score.addDqPoints(20);
        assertEquals(10, score.getPendingDqPenalty());
        score.addDqPoints(15);
        assertEquals(0, score.getPendingDqPenalty());
        assertEquals(5, score.getDqPoints());
        assertEquals(0, score.getPendingMqPenalty());
    }

    @Test
    void mediatorUsesAllRankedDebatersAndOnlyAccumulatesMqDebt() {
        Instant at = Instant.now().truncatedTo(ChronoUnit.SECONDS).minusSeconds(120);
        when(scores.findByUserKeycloakSubAndCategoryId("a", 1L)).thenReturn(Optional.of(score));
        for (int i = 0; i < 4; i++) {
            String sub = "bcde".substring(i, i + 1);
            var debater = new UserProfile(sub, sub, sub + "@example.org");
            when(users.findByKeycloakSubForUpdate(sub)).thenReturn(Optional.of(debater));
            var prior = new UserCategoryScore(debater, 1L);
            prior.setDqPoints(10 + 5 * i);
            when(history.findFirstByUserSubAndCategoryIdAndRecordedAtLessThanEqualOrderByRecordedAtDescIdDesc(sub, 1L, at))
                    .thenReturn(Optional.of(new UserScoreHistory(prior, at.minusSeconds(1))));
        }
        assertTrue(service.apply(new DebateOffense(UUID.randomUUID(), "a", 1L, "MEDIATOR",
                "ABSENCE", true, at, List.of("b", "c", "d"))));
        assertEquals(10, score.getPendingMqPenalty());
        assertTrue(service.apply(new DebateOffense(UUID.randomUUID(), "a", 1L, "MEDIATOR",
                "LATE_WITHDRAWAL", true, at, List.of("b", "c", "d", "e"))));
        assertEquals(25, score.getPendingMqPenalty());
        assertEquals(0, score.getPendingDqPenalty());
        score.addMqPoints(30);
        assertEquals(5, score.getMqPoints());
    }

    @Test
    void rankedAbsenceIsIdempotentAndStoresUnpaidPoints() {
        Instant when = Instant.now().minusSeconds(30).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        var request = new DebateOffense(UUID.randomUUID(), "a", 1L, "DEBATER", "ABSENCE", true, when, List.of("a", "b"));
        when(users.findByKeycloakSubForUpdate("a")).thenReturn(Optional.of(user));
        when(scores.findByUserKeycloakSubAndCategoryId("a", 1L)).thenReturn(Optional.of(score));
        when(offenses.existsByDebateIdAndUserSubAndRole(request.debateId(), "a", "DEBATER"))
                .thenReturn(false, true);

        assertTrue(service.apply(request));
        assertEquals(25, score.getPendingDqPenalty());
        assertFalse(service.apply(request));
        assertEquals(25, score.getPendingDqPenalty());
        verify(profiles).changeAccountStatus(eq("a"), argThat(change ->
                change.status() == AccountStatus.SUSPENDED && change.suspendedUntil().equals(when.plusSeconds(24 * 3600))));
        verify(offenses, times(1)).save(any());
    }

    @Test
    void rankedAbsencePenaltySupportsFourDebaters() {
        Instant at = Instant.now().minusSeconds(30);
        var request = new DebateOffense(UUID.randomUUID(), "a", 1L, "DEBATER", "ABSENCE",
                true, at, List.of("a", "b", "c", "d"));
        when(users.findByKeycloakSubForUpdate("a")).thenReturn(Optional.of(user));
        when(scores.findByUserKeycloakSubAndCategoryId("a", 1L)).thenReturn(Optional.of(score));
        for (String sub : List.of("a", "b", "c", "d")) {
            var historic = new UserCategoryScore(new UserProfile(sub, sub, sub + "@example.org"), 1L);
            when(history.findFirstByUserSubAndCategoryIdAndRecordedAtLessThanEqualOrderByRecordedAtDescIdDesc(
                    sub, 1L, at)).thenReturn(Optional.of(new UserScoreHistory(historic, at.minusSeconds(1))));
        }

        assertTrue(service.apply(request));
        assertEquals(25, score.getPendingDqPenalty());
    }

    @Test
    void lateWithdrawalWithoutOpponentHasNoPointPenaltyOrSuspension() {
        when(users.findByKeycloakSubForUpdate("a")).thenReturn(Optional.of(user));
        var request = new DebateOffense(UUID.randomUUID(), "a", 1L, "DEBATER", "LATE_WITHDRAWAL",
                true, Instant.now(), List.of("a"));
        assertTrue(service.apply(request));
        verifyNoInteractions(scores, profiles);
        verify(offenses).save(any());
    }

    @Test
    void sixthRankedOffenseBansButTwoMonthsWithoutOffensesReduceTheStage() {
        Instant now = Instant.now().minusSeconds(30).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        when(users.findByKeycloakSubForUpdate("a")).thenReturn(Optional.of(user));
        var previous = new Offense(UUID.randomUUID(), "a", 1L, "DEBATER", "ABSENCE", true,
                true, 5, 0, now.minusSeconds(3600));
        when(offenses.findAllByUserSubAndRanked("a", true))
                .thenReturn(List.of(previous));
        var request = new DebateOffense(UUID.randomUUID(), "a", 1L, "DEBATER", "ABSENCE", true, now, List.of("a"));
        service.apply(request);
        verify(profiles).changeAccountStatus(eq("a"), argThat(change -> change.status() == AccountStatus.BANNED));

        reset(profiles);
        var priorTwoMonths = new Offense(UUID.randomUUID(), "a", 1L, "DEBATER", "ABSENCE", true,
                true, 5, 0, now.atZone(java.time.ZoneOffset.UTC).minusMonths(2).toInstant());
        when(offenses.findAllByUserSubAndRanked("a", true))
                .thenReturn(List.of(priorTwoMonths));
        service.apply(new DebateOffense(UUID.randomUUID(), "a", 1L, "DEBATER", "ABSENCE", true, now, List.of("a")));
        verify(profiles).changeAccountStatus(eq("a"), argThat(change ->
                change.status() == AccountStatus.SUSPENDED && change.suspendedUntil().equals(now.plusSeconds(384L * 3600))));
    }

    @Test
    void unknownHistoricalBaselineIsNotReplacedWithCurrentScore() {
        when(users.findByKeycloakSubForUpdate("a")).thenReturn(Optional.of(user));
        var baseline = new UserScoreHistory(score, Instant.now());
        org.springframework.test.util.ReflectionTestUtils.setField(baseline, "baseline", true);
        when(history.findFirstByUserSubAndCategoryIdOrderByRecordedAtAscIdAsc("a", 1L)).thenReturn(Optional.of(baseline));
        Instant at = Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.SECONDS);
        var request = new DebateOffense(UUID.randomUUID(), "a", 1L, "DEBATER", "ABSENCE",
                true, at, List.of("a", "b"));
        assertThrows(ResultConflictException.class, () -> service.apply(request));
        verify(offenses, never()).save(any());

        var evidence = mock(UserScoreHistoryRepository.OffenseScoreEvidence.class);
        when(evidence.getDqPoints()).thenReturn(200);
        when(evidence.getRankedDebatesCompleted()).thenReturn(6);
        when(history.findFirstByUserSubOrderByRecordedAtAscIdAsc("a")).thenReturn(Optional.of(baseline));
        when(history.findEvidence("a", 1L, at)).thenReturn(Optional.of(evidence));
        when(scores.findByUserKeycloakSubAndCategoryId("a", 1L)).thenReturn(Optional.of(score));
        assertTrue(service.apply(request));
        assertEquals(11, score.getPendingDqPenalty());
    }

    @Test
    void aLateArrivalRecalculatesFollowingStagesWithoutChargingTheirPointsAgain() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS).minusSeconds(30);
        var second = new Offense(UUID.randomUUID(), "a", 1L, "DEBATER", "ABSENCE", true,
                true, 1, 25, now.minusSeconds(30));
        var third = new Offense(UUID.randomUUID(), "a", 1L, "DEBATER", "ABSENCE", true,
                true, 2, 25, now);
        when(offenses.findAllByUserSubAndRanked("a", true)).thenReturn(List.of(third, second));
        when(scores.findByUserKeycloakSubAndCategoryId("a", 1L)).thenReturn(Optional.of(score));
        score.applyDqPenalty(50);
        assertTrue(service.apply(new DebateOffense(UUID.randomUUID(), "a", 1L, "DEBATER", "ABSENCE",
                true, now.minusSeconds(60), List.of("b", "a"))));

        assertEquals(2, second.getStageAfter());
        assertEquals(3, third.getStageAfter());
        assertEquals(75, score.getPendingDqPenalty());
        verify(profiles).changeAccountStatus(eq("a"), argThat(change ->
                change.status() == AccountStatus.SUSPENDED && change.suspendedUntil().equals(now.plusSeconds(96L * 3600))));
        var order = inOrder(users, history);
        order.verify(users).findByKeycloakSubForUpdate("a");
        order.verify(users).findByKeycloakSubForUpdate("b");
        order.verify(history).findFirstByUserSubAndCategoryIdAndRecordedAtLessThanEqualOrderByRecordedAtDescIdDesc(
                "b", 1L, now.minusSeconds(60));
    }

    @Test
    void decayUsesTheCalendarAnniversaryWhenTheTargetMonthIsShorter() {
        Instant previousAt = Instant.parse("2024-12-31T12:00:00Z");
        when(offenses.findAllByUserSubAndRanked("a", false)).thenReturn(List.of(new Offense(
                UUID.randomUUID(), "a", 1L, "DEBATER", "ABSENCE", false, true, 2, 0, previousAt)));
        assertTrue(service.apply(new DebateOffense(UUID.randomUUID(), "a", 1L, "DEBATER", "ABSENCE",
                false, Instant.parse("2025-02-28T12:00:00Z"), List.of("a", "b"))));
        verify(offenses).save(argThat(offense -> offense.getStageAfter() == 2));
    }
}
