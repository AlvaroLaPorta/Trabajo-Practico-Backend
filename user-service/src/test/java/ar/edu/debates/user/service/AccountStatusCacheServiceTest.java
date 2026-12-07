package ar.edu.debates.user.service;

import ar.edu.debates.common.api.AccountStatus;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AccountStatusCacheServiceTest {
    @Test
    void publishesTheRawStatusUnderTheKeyTheGatewayReads() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        new AccountStatusCacheService(redisTemplate).publish("sub-123", AccountStatus.BANNED);

        verify(valueOps).set("user:status:sub-123", "BANNED");
    }
}
