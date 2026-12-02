package com.sihwan.market.notification;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 모든 로그인 회원(구매자·판매자·관리자)이 자기 알림만 본다. */
@RestController
public class NotificationController {

    private final NotificationMapper notifications;

    public NotificationController(NotificationMapper notifications) {
        this.notifications = notifications;
    }

    @GetMapping("/api/me/notifications")
    public List<NotificationMapper.Row> list(@AuthenticationPrincipal Jwt jwt,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return notifications.findByMember(memberId(jwt), safeSize, Math.max(page, 0) * safeSize);
    }

    @GetMapping("/api/me/notifications/unread-count")
    public Map<String, Long> unread(@AuthenticationPrincipal Jwt jwt) {
        return Map.of("count", notifications.unreadCount(memberId(jwt)));
    }

    @PostMapping("/api/me/notifications/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        notifications.markRead(memberId(jwt), id);
    }

    @PostMapping("/api/me/notifications/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void readAll(@AuthenticationPrincipal Jwt jwt) {
        notifications.markAllRead(memberId(jwt));
    }

    private static long memberId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
