package com.sihwan.market.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 요청 제한. 주문은 사용자별, 로그인·가입·메일 발송 요청은 IP별로 슬라이딩 윈도우(근사)로 횟수를 센다.
 * Redis가 죽으면 제한 없이 통과시킨다(서비스가 멈추는 것보다 낫다고 봤다).
 */
@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(RateLimitInterceptor.class);
    // 슬라이딩 윈도우 근사: 지금 구간의 횟수 + 이전 구간 횟수 × (이전 구간이 아직 겹치는 비율).
    // 고정 구간이라 경계에서 한도의 2배까지 통과하던 문제를 줄인다. 첫 요청에서만 만료 시간을 건다
    private static final DefaultRedisScript<Long> COUNT = new DefaultRedisScript<>("""
            local n = redis.call('INCR', KEYS[1])
            if n == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end
            local prev = tonumber(redis.call('GET', KEYS[2])) or 0
            return n + math.floor(prev * tonumber(ARGV[2]))
            """, Long.class);

    private static final java.util.Set<String> IP_LIMITED = java.util.Set.of("/api/auth/login", "/api/auth/signup",
            "/api/auth/password/forgot", "/api/me/email/resend");

    private final StringRedisTemplate redis;
    private final int orderLimit;
    private final int orderWindow;
    private final int loginLimit;
    private final int loginWindow;

    public RateLimitInterceptor(StringRedisTemplate redis,
                                @Value("${app.rate-limit.order-limit}") int orderLimit,
                                @Value("${app.rate-limit.order-window-seconds}") int orderWindow,
                                @Value("${app.rate-limit.login-limit}") int loginLimit,
                                @Value("${app.rate-limit.login-window-seconds}") int loginWindow) {
        this.redis = redis;
        this.orderLimit = orderLimit;
        this.orderWindow = orderWindow;
        this.loginLimit = loginLimit;
        this.loginWindow = loginWindow;
    }

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) throws Exception {
        String path = req.getRequestURI();
        boolean allowed = true;
        int retryAfter = 0;
        if (path.equals("/api/orders")) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null) {
                allowed = within("order:" + auth.getName(), orderLimit, orderWindow);
                retryAfter = orderWindow;
            }
        } else if (IP_LIMITED.contains(path)) {
            // 로그인, 가입, 메일을 보내는 요청은 IP별로 센다
            allowed = within(path + ":" + req.getRemoteAddr(), loginLimit, loginWindow);
            retryAfter = loginWindow;
        }
        if (!allowed) {
            res.setStatus(429);
            res.setHeader("Retry-After", String.valueOf(retryAfter));
            res.setContentType("application/json;charset=UTF-8");
            res.getWriter().write("{\"status\":429,\"code\":\"TOO_MANY_REQUESTS\",\"message\":\"요청이 너무 많습니다. 잠시 후 다시 시도해 주세요\"}");
        }
        return allowed;
    }

    private boolean within(String subject, int limit, int windowSeconds) {
        try {
            long windowMs = windowSeconds * 1000L;
            long now = System.currentTimeMillis();
            long index = now / windowMs;
            double prevWeight = 1.0 - (now % windowMs) / (double) windowMs; // 구간 시작 직후엔 이전 구간이 거의 다 겹친다
            Long n = redis.execute(COUNT, List.of("rate:" + subject + ":" + index, "rate:" + subject + ":" + (index - 1)),
                    String.valueOf(windowSeconds * 2), String.valueOf(prevWeight));
            return n == null || n <= limit;
        } catch (RuntimeException e) {
            log.warn("요청 제한 확인 실패, 통과시킴: {}", e.toString());
            return true;
        }
    }
}
