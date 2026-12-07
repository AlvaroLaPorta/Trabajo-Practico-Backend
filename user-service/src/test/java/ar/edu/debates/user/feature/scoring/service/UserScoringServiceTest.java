package ar.edu.debates.user.feature.scoring.service;

import ar.edu.debates.user.feature.scoring.domain.AppliedResult;
import ar.edu.debates.user.feature.scoring.domain.UserCategoryScore;
import ar.edu.debates.user.feature.profile.domain.UserProfile;
import ar.edu.debates.user.feature.scoring.repository.AppliedResultRepository;
import ar.edu.debates.user.feature.scoring.repository.UserCategoryScoreRepository;
import ar.edu.debates.user.feature.scoring.repository.UserScoreHistoryRepository;
import ar.edu.debates.user.feature.profile.repository.UserProfileRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class UserScoringServiceTest {
    @Test
    void appliesFourDebaterMiddleTieUsingEachOpponentsPreviousRating() {
        var users = mock(UserProfileRepository.class);
        var scores = mock(UserCategoryScoreRepository.class);
        var service = new UserScoringService(mock(AppliedResultRepository.class), users, scores,
                mock(UserScoreHistoryRepository.class));
        var first = rankedScore(users, scores, "first", 100);
        var second = rankedScore(users, scores, "second", 90);
        var tiedWithSecond = rankedScore(users, scores, "third", 110);
        var fourth = rankedScore(users, scores, "fourth", 100);
        var result = new DebateResultCommand(UUID.randomUUID(), 1L, false, false, List.of(
                new DebateResultCommand.ParticipantResult("first", 1),
                new DebateResultCommand.ParticipantResult("second", 2),
                new DebateResultCommand.ParticipantResult("third", 2),
                new DebateResultCommand.ParticipantResult("fourth", 4)), null, null);

        assertTrue(service.applyResult(result));
        assertEquals(List.of(125, 91, 109, 75),
                List.of(first.getDqPoints(), second.getDqPoints(), tiedWithSecond.getDqPoints(), fourth.getDqPoints()));
    }

    @Test
    void appliesAResultOnlyOnceWhenTheSameDebateIsRetried() {
        AppliedResultRepository appliedResults = mock(AppliedResultRepository.class);
        UserProfileRepository users = mock(UserProfileRepository.class);
        UserCategoryScoreRepository scores = mock(UserCategoryScoreRepository.class);
        AtomicReference<AppliedResult> appliedResult = new AtomicReference<>();
        Map<String, UserCategoryScore> scoreByUser = new java.util.HashMap<>();

        when(appliedResults.findByDebateId(any())).thenAnswer(
                invocation -> Optional.ofNullable(appliedResult.get()));
        when(appliedResults.save(any())).thenAnswer(invocation -> {
            AppliedResult result = invocation.getArgument(0);
            appliedResult.set(result);
            return result;
        });
        when(users.findByKeycloakSubForUpdate("winner"))
                .thenReturn(Optional.of(new UserProfile("winner", "winner", "winner@example.com")));
        when(users.findByKeycloakSubForUpdate("loser"))
                .thenReturn(Optional.of(new UserProfile("loser", "loser", "loser@example.com")));
        when(scores.findByUserKeycloakSubAndCategoryId(any(), any())).thenAnswer(invocation ->
                Optional.ofNullable(scoreByUser.get(invocation.getArgument(0))));
        when(scores.save(any())).thenAnswer(invocation -> {
            UserCategoryScore score = invocation.getArgument(0);
            scoreByUser.put(score.getUser().getKeycloakSub(), score);
            return score;
        });

        UserScoringService service = new UserScoringService(appliedResults, users, scores,
                mock(ar.edu.debates.user.feature.scoring.repository.UserScoreHistoryRepository.class));
        DebateResultCommand command = new DebateResultCommand(
                java.util.UUID.randomUUID(), 1L, false, false,
                List.of(new DebateResultCommand.ParticipantResult("winner", 1),
                        new DebateResultCommand.ParticipantResult("loser", 2)),
                null, null);

        assertTrue(service.applyResult(command));
        assertFalse(service.applyResult(command));
        assertEquals(25, scoreByUser.get("winner").getDqPoints());
        assertEquals(0, scoreByUser.get("loser").getDqPoints());
    }

    private static UserCategoryScore rankedScore(UserProfileRepository users, UserCategoryScoreRepository scores,
                                                 String sub, int dq) {
        var user = new UserProfile(sub, sub, sub + "@example.com");
        var score = new UserCategoryScore(user, 1L);
        score.setDqPoints(dq);
        when(users.findByKeycloakSubForUpdate(sub)).thenReturn(Optional.of(user));
        when(scores.findByUserKeycloakSubAndCategoryId(sub, 1L)).thenReturn(Optional.of(score));
        return score;
    }
}
