package ar.edu.debates.user.feature.profile.service;

import ar.edu.debates.common.api.AccountStatus;
import ar.edu.debates.common.security.CurrentUser;
import ar.edu.debates.user.feature.accountoutbox.repository.AccountStatusEventRepository;
import ar.edu.debates.user.feature.profile.domain.UserProfile;
import ar.edu.debates.user.feature.profile.repository.UserProfileRepository;
import ar.edu.debates.user.feature.scoring.repository.UserCategoryScoreRepository;
import ar.edu.debates.user.feature.scoring.repository.UserScoreHistoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.times;

class UserProfileServiceCacheTest {
    private static final Duration CACHE_TTL = Duration.ofMinutes(5);

    private final UserProfileRepository users = mock(UserProfileRepository.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private UserProfileService service;

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(values);
        service = new UserProfileService(users, mock(UserCategoryScoreRepository.class), redis,
                CACHE_TTL, mock(AccountStatusEventRepository.class), mock(UserScoreHistoryRepository.class));
    }

    @Test
    void bannedStatusDoesNotExpireFromRedis() {
        UserProfile banned = user(AccountStatus.BANNED, null);
        when(users.findByKeycloakSub("sub-1")).thenReturn(Optional.of(banned));

        service.getOrProvisionCurrentUser(new CurrentUser("sub-1", "alice", "alice@test.local", true));

        verify(values).set("user:status:sub-1", "BANNED");
        verify(values, never()).set(eq("user:status:sub-1"), eq("BANNED"), any(Duration.class));
    }

    @Test
    void suspendedStatusRemainsCachedPastItsExpiryDeadline() {
        UserProfile suspended = user(AccountStatus.SUSPENDED, Instant.now().plus(Duration.ofHours(1)));
        when(users.findByKeycloakSub("sub-1")).thenReturn(Optional.of(suspended));

        service.getOrProvisionCurrentUser(new CurrentUser("sub-1", "alice", "alice@test.local", true));

        var ttl = org.mockito.ArgumentCaptor.forClass(Duration.class);
        verify(values).set(eq("user:status:sub-1"), eq("SUSPENDED"), ttl.capture());
        assertTrue(ttl.getValue().compareTo(Duration.ofHours(1)) > 0);
    }

    @Test
    void activeStatusKeepsTheNormalCacheTtl() {
        when(users.findByKeycloakSub("sub-1"))
                .thenReturn(Optional.of(user(AccountStatus.ACTIVE, null)));

        service.getOrProvisionCurrentUser(new CurrentUser("sub-1", "alice", "alice@test.local", true));

        verify(values).set("user:status:sub-1", "ACTIVE", CACHE_TTL);
    }

    @Test
    void eligibilityLookupProvisionProfileOnFirstContact() {
        var scores = mock(UserCategoryScoreRepository.class);
        var scoreHistory = mock(UserScoreHistoryRepository.class);
        var newUser = new UserProfile("new-sub", "new-user", "new@example.org");
        when(users.findByKeycloakSub("new-sub")).thenReturn(Optional.empty(), Optional.of(newUser));
        when(users.save(any(UserProfile.class))).thenReturn(newUser);
        when(scores.findByUserKeycloakSubAndCategoryId("new-sub", 8L)).thenReturn(Optional.empty());
        service = new UserProfileService(users, scores, redis, CACHE_TTL,
                mock(AccountStatusEventRepository.class), scoreHistory);

        var eligibility = service.getOrProvisionEligibility(
                new CurrentUser("new-sub", "new-user", "new@example.org", true), 8L);

        org.junit.jupiter.api.Assertions.assertEquals("new-sub", eligibility.sub());
        org.junit.jupiter.api.Assertions.assertEquals(0, eligibility.casualDebatesCount());
        org.junit.jupiter.api.Assertions.assertTrue(newUser.isEmailVerified());
        verify(users).save(any(UserProfile.class));
        verify(users, times(2)).findByKeycloakSub("new-sub");
    }

    private static UserProfile user(AccountStatus status, Instant suspendedUntil) {
        UserProfile user = new UserProfile("sub-1", "alice", "alice@test.local");
        user.setAccountStatus(status);
        user.setSuspendedUntil(suspendedUntil);
        return user;
    }
}
