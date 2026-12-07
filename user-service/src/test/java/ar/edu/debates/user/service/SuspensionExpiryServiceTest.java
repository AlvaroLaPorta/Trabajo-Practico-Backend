package ar.edu.debates.user.service;

import ar.edu.debates.common.api.AccountStatus;
import ar.edu.debates.user.feature.profile.domain.UserProfile;
import ar.edu.debates.user.feature.profile.repository.UserProfileRepository;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SuspensionExpiryServiceTest {
    private final UserProfileRepository userRepository = mock(UserProfileRepository.class);
    private final AccountStatusCacheService cacheService = mock(AccountStatusCacheService.class);
    private final SuspensionExpiryService service = new SuspensionExpiryService(
            userRepository, cacheService, mock(PlatformTransactionManager.class));

    @Test
    void reactivatesAccountsWhoseSuspensionAlreadyExpiredAndUpdatesTheCache() {
        Instant now = Instant.parse("2026-11-21T12:00:00Z");
        UserProfile expired = new UserProfile("sub-expired", "expired", "expired@test.local");
        expired.setAccountStatus(AccountStatus.SUSPENDED);
        expired.setSuspendedUntil(now.minusSeconds(1));
        when(userRepository.findAllByAccountStatusAndSuspendedUntilLessThanEqual(
                eq(AccountStatus.SUSPENDED), eq(now))).thenReturn(List.of(expired));
        when(userRepository.findByIdForUpdate(any())).thenReturn(Optional.of(expired));

        int reactivated = service.reactivateExpiredSuspensions(now);

        assertEquals(1, reactivated);
        assertEquals(AccountStatus.ACTIVE, expired.getAccountStatus());
        assertEquals(null, expired.getSuspendedUntil());
        verify(cacheService).publish("sub-expired", AccountStatus.ACTIVE);
    }

    @Test
    void doesNothingWhenNoSuspensionHasExpiredYet() {
        Instant now = Instant.parse("2026-11-21T12:00:00Z");
        when(userRepository.findAllByAccountStatusAndSuspendedUntilLessThanEqual(
                eq(AccountStatus.SUSPENDED), eq(now))).thenReturn(List.of());

        int reactivated = service.reactivateExpiredSuspensions(now);

        assertEquals(0, reactivated);
        verifyNoInteractions(cacheService);
    }
}
