package com.sihwan.market.config;

import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Redis가 죽으면 요청마다 연결 시도로 시간을 쓰므로, 연속으로 실패하면 잠시 호출 자체를 건너뛴다.
 * 모든 Redis 명령이 execute를 지나므로 여기 한 곳에서 막는다. 건너뛸 때는 연결 실패와 같은 예외를 던져
 * 기존 호출부의 "Redis 없이 진행" 처리(캐시는 DB로, 요청 제한과 락과 선점은 없이)가 그대로 동작한다.
 */
@Component
public class BreakerRedisTemplate extends StringRedisTemplate {

    private final int threshold;
    private final long openMillis;
    private final AtomicInteger failures = new AtomicInteger();
    private volatile long openUntil;

    public BreakerRedisTemplate(RedisConnectionFactory factory,
                                @Value("${app.redis.breaker-failures:3}") int threshold,
                                @Value("${app.redis.breaker-open-seconds:10}") double openSeconds) {
        super(factory);
        this.threshold = threshold;
        this.openMillis = (long) (openSeconds * 1000);
    }

    @Override
    public <T> T execute(RedisCallback<T> action, boolean exposeConnection, boolean pipeline) {
        if (System.currentTimeMillis() < openUntil) {
            throw new RedisConnectionFailureException("Redis 호출을 잠시 건너뜁니다(연속 실패)");
        }
        try {
            T result = super.execute(action, exposeConnection, pipeline);
            failures.set(0);
            return result;
        } catch (RedisConnectionFailureException | QueryTimeoutException e) {
            // 열린 시간이 지나면 한 번 시험해 보고, 또 실패하면 곧바로 다시 닫는다
            if (failures.incrementAndGet() >= threshold) {
                openUntil = System.currentTimeMillis() + openMillis;
            }
            throw e;
        }
    }
}
