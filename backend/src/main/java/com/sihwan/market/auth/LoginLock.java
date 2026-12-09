package com.sihwan.market.auth;

import java.time.Duration;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * 계정별 로그인 잠금. 한 이메일로 연속 실패하면 잠시 막는다 (IP를 바꿔도 막힌다).
 * Redis가 죽으면 잠그지 않고 통과시킨다(IP별 요청 제한과 같은 방침).
 */
@Component
public class LoginLock {

    private static final Logger log = LoggerFactory.getLogger(LoginLock.class);

    private final StringRedisTemplate redis;
    private final int maxFailures;
    private final Duration lockFor;

    public LoginLock(StringRedisTemplate redis, @Value("${app.auth.login-max-failures:5}") int maxFailures,
                     @Value("${app.auth.login-lock-minutes:15}") int lockMinutes) {
        this.redis = redis;
        this.maxFailures = maxFailures;
        this.lockFor = Duration.ofMinutes(lockMinutes);
    }

    /** 잠겨 있으면 429. 비밀번호를 맞혀 보기 전에 부른다. */
    public void check(String email) {
        try {
            String n = redis.opsForValue().get(key(email));
            if (n != null && Integer.parseInt(n) >= maxFailures) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                        "로그인에 여러 번 실패해 잠시 잠겼습니다. 잠시 후 다시 시도해 주세요");
            }
        } catch (ResponseStatusException e) {
            throw e;
        } catch (RuntimeException e) {
            log.warn("로그인 잠금 확인 실패, 통과시킴: {}", e.toString());
        }
    }

    public void fail(String email) {
        try {
            Long n = redis.opsForValue().increment(key(email));
            if (n != null && n == 1) {
                redis.expire(key(email), lockFor); // 첫 실패부터 구간을 센다. 잠기면 그 시점부터 풀릴 때까지 같은 키
            }
            if (n != null && n == maxFailures) {
                redis.expire(key(email), lockFor); // 잠기는 순간부터 다시 잠금 시간만큼
            }
        } catch (RuntimeException e) {
            log.warn("로그인 실패 기록 실패: {}", e.toString());
        }
    }

    public void reset(String email) {
        try {
            redis.delete(key(email));
        } catch (RuntimeException e) {
            log.warn("로그인 실패 기록 삭제 실패: {}", e.toString());
        }
    }

    private static String key(String email) {
        return "loginfail:" + email.toLowerCase(Locale.ROOT);
    }
}
