package ar.edu.debates.user.feature.profile.service;

import ar.edu.debates.user.feature.accountoutbox.repository.AccountStatusEventRepository;
import ar.edu.debates.user.feature.profile.domain.UserProfile;
import ar.edu.debates.user.feature.profile.repository.UserProfileRepository;
import ar.edu.debates.user.feature.scoring.domain.UserCategoryScore;
import ar.edu.debates.user.feature.scoring.repository.UserCategoryScoreRepository;
import ar.edu.debates.user.feature.scoring.repository.UserScoreHistoryRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class UserProfileServiceMediatorEligibilityTest {
    @Test
    void filtersMediatorByMqForTheDebateCategory() {
        var users = mock(UserProfileRepository.class);
        var scores = mock(UserCategoryScoreRepository.class);
        var service = new UserProfileService(users, scores, mock(StringRedisTemplate.class), Duration.ofMinutes(5),
                mock(AccountStatusEventRepository.class), mock(UserScoreHistoryRepository.class));
        var eligible = new UserProfile("eligible", "eligible", "eligible@example.test");
        var belowThreshold = new UserProfile("below", "below", "below@example.test");
        when(users.findAllByKeycloakSubIn(List.of("eligible", "below")))
                .thenReturn(List.of(eligible, belowThreshold));
        var eligibleScore = new UserCategoryScore(eligible, 12L);
        eligibleScore.setMqPoints(2_400);
        var belowScore = new UserCategoryScore(belowThreshold, 12L);
        belowScore.setMqPoints(2_399);
        when(scores.findByUserKeycloakSubAndCategoryId("eligible", 12L)).thenReturn(Optional.of(eligibleScore));
        when(scores.findByUserKeycloakSubAndCategoryId("below", 12L)).thenReturn(Optional.of(belowScore));

        var result = service.findEligibleMediators(
                new ar.edu.debates.user.feature.scoring.dto.MediatorEligibilityRequest(
                        12L, 2_400, List.of("eligible", "below")));

        assertEquals(List.of("eligible"), result);
    }
}
