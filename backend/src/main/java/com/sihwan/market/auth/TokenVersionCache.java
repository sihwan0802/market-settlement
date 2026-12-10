package com.sihwan.market.auth;

import com.sihwan.market.member.MemberMapper;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 토큰 버전 확인 결과 캐시. 인증 요청마다 DB를 조회하던 것을 줄인다.
 * 버전이 바뀌는 곳(비밀번호 변경, 로그아웃, 탈퇴, 정지·해제)은 커밋 뒤에 {@link #evictAfterCommit}으로 지운다.
 * 지우기에 실패해도 TTL이 지나면 DB 값으로 돌아온다. Redis가 죽으면 DB를 바로 본다.
 */
@Component
public class TokenVersionCache {

    private static final Logger log = LoggerFactory.getLogger(TokenVersionCache.class);

    private final StringRedisTemplate redis;
    private final MemberMapper members;
    private final Duration ttl;

    public TokenVersionCache(StringRedisTemplate redis, MemberMapper members,
                             @Value("${app.auth.token-version-ttl-seconds:30}") long ttlSeconds) {
        this.redis = redis;
        this.members = members;
        this.ttl = Duration.ofSeconds(ttlSeconds);
    }

    /** 탈퇴·정지 상태가 아니면 현재 토큰 버전. 없는 값은 캐시하지 않는다. */
    public Optional<Integer> activeVersion(long memberId) {
        if (ttl.isZero()) {
            return members.activeTokenVersion(memberId);
        }
        try {
            String v = redis.opsForValue().get(key(memberId));
            if (v != null) {
                return Optional.of(Integer.parseInt(v));
            }
        } catch (RuntimeException e) {
            log.warn("토큰 버전 캐시 조회 실패, DB로 확인: {}", e.toString());
            return members.activeTokenVersion(memberId);
        }
        Optional<Integer> fresh = members.activeTokenVersion(memberId);
        fresh.ifPresent(v -> {
            try {
                redis.opsForValue().set(key(memberId), v.toString(), ttl);
            } catch (RuntimeException e) {
                log.warn("토큰 버전 캐시 저장 실패: {}", e.toString());
            }
        });
        return fresh;
    }

    public void evictAfterCommit(long memberId) {
        Runnable evict = () -> {
            try {
                redis.delete(key(memberId));
            } catch (RuntimeException e) {
                log.warn("토큰 버전 캐시 삭제 실패, TTL 뒤 갱신: {}", e.toString());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evict.run();
                }
            });
        } else {
            evict.run();
        }
    }

    private static String key(long memberId) {
        return "tokenver:" + memberId;
    }
}
