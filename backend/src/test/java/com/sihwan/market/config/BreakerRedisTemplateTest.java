package com.sihwan.market.config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisCallback;

class BreakerRedisTemplateTest {

    private final RedisConnectionFactory factory = mock(RedisConnectionFactory.class);

    private BreakerRedisTemplate template(double openSeconds) {
        BreakerRedisTemplate t = new BreakerRedisTemplate(factory, 3, openSeconds);
        t.afterPropertiesSet();
        return t;
    }

    @Test
    void skips_redis_after_consecutive_failures_and_retries_after_open_time() throws Exception {
        when(factory.getConnection()).thenThrow(new RedisConnectionFailureException("down"));
        BreakerRedisTemplate redis = template(0.3);

        for (int i = 0; i < 6; i++) {
            assertThrows(RedisConnectionFailureException.class, () -> redis.opsForValue().get("k"));
        }
        verify(factory, times(3)).getConnection();      // 3번 실패한 뒤에는 연결을 시도하지 않는다

        Thread.sleep(400);
        assertThrows(RedisConnectionFailureException.class, () -> redis.opsForValue().get("k"));
        verify(factory, times(4)).getConnection();      // 열린 시간이 지나면 한 번 시험한다
        assertThrows(RedisConnectionFailureException.class, () -> redis.opsForValue().get("k"));
        verify(factory, times(4)).getConnection();      // 실패하면 곧바로 다시 닫힌다
    }

    @Test
    void success_resets_the_failure_count() {
        RedisConnection ok = mock(RedisConnection.class);
        when(factory.getConnection())
                .thenThrow(new RedisConnectionFailureException("down"))
                .thenThrow(new RedisConnectionFailureException("down"))
                .thenReturn(ok)
                .thenThrow(new RedisConnectionFailureException("down"))
                .thenThrow(new RedisConnectionFailureException("down"))
                .thenReturn(ok);
        BreakerRedisTemplate redis = template(10);

        for (int i = 0; i < 6; i++) {                   // 실패2, 성공, 실패2, 성공: 연속 3번이 없어 계속 호출한다
            try {
                redis.execute((RedisCallback<Object>) c -> null);
            } catch (RedisConnectionFailureException ignored) {
            }
        }
        verify(factory, times(6)).getConnection();
        assertDoesNotThrow(() -> redis.execute((RedisCallback<Object>) c -> null));
    }
}
