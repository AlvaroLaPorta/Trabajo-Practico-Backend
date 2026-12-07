package ar.edu.debates.user.feature.accountoutbox;

import ar.edu.debates.user.feature.accountoutbox.domain.AccountStatusEvent;
import ar.edu.debates.user.feature.accountoutbox.repository.AccountStatusEventRepository;
import ar.edu.debates.user.feature.accountoutbox.service.AccountStatusOutboxDispatcher;
import ar.edu.debates.common.api.AccountStatus;
import ar.edu.debates.user.feature.profile.domain.UserProfile;
import ar.edu.debates.user.feature.profile.dto.ChangeAccountStatusRequest;
import ar.edu.debates.user.feature.profile.repository.UserProfileRepository;
import ar.edu.debates.user.feature.profile.service.UserProfileService;
import ar.edu.debates.user.feature.scoring.repository.UserCategoryScoreRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpMethod;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class AccountStatusOutboxTest {
    @Test
    void restrictiveStatusIsEnqueuedWithTheAccountUpdate() {
        var users = mock(UserProfileRepository.class);
        var events = mock(AccountStatusEventRepository.class);
        var redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked") ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        UserProfile user = new UserProfile("sub", "user", "user@example.org");
        when(users.findByKeycloakSubForUpdate("sub")).thenReturn(Optional.of(user));
        var service = new UserProfileService(users, mock(UserCategoryScoreRepository.class), redis,
                Duration.ofMinutes(5), events,
                mock(ar.edu.debates.user.feature.scoring.repository.UserScoreHistoryRepository.class));

        service.changeAccountStatus("sub", new ChangeAccountStatusRequest(AccountStatus.BANNED, null));

        assertEquals(AccountStatus.BANNED, user.getAccountStatus());
        verify(events).save(argThat(event -> event.getUserSub().equals("sub")
                && event.getStatus() == AccountStatus.BANNED && event.getOccurredAt() != null));
    }

    @Test
    void deliveryFailureIsRetriedAndSuccessMarksTheEventDelivered() {
        Instant now = Instant.now();
        var event = new AccountStatusEvent("sub", AccountStatus.SUSPENDED, now);
        UUID id = UUID.randomUUID();
        ReflectionTestUtils.setField(event, "id", id);
        var events = mock(AccountStatusEventRepository.class);
        when(events.findByDeliveredAtIsNullAndNextAttemptAtLessThanEqualOrderByOccurredAtAsc(any(), any()))
                .thenReturn(List.of(event));
        when(events.findByIdForUpdate(id)).thenReturn(Optional.of(event));
        var transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        RestClient.Builder builder = RestClient.builder().baseUrl("http://debate");
        var server = MockRestServiceServer.bindTo(builder).build();
        var dispatcher = new AccountStatusOutboxDispatcher(events, builder.build(), transactionManager);
        server.expect(requestTo("http://debate/internal/accounts/sub/status-changed"))
                .andExpect(method(HttpMethod.POST)).andRespond(withServerError());
        dispatcher.dispatch(now);
        assertEquals(1, event.getAttempts());
        assertNull(event.getDeliveredAt());
        server.verify();

        server.reset();
        server.expect(requestTo("http://debate/internal/accounts/sub/status-changed"))
                .andExpect(content().json("{\"status\":\"SUSPENDED\",\"occurredAt\":\"" + now + "\"}"))
                .andRespond(withNoContent());
        dispatcher.dispatch(now.plusSeconds(10));
        assertNotNull(event.getDeliveredAt());
        server.verify();
    }
}
