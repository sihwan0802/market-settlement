package com.sihwan.market.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** 매일 새벽에 쿠폰 만료 임박을 알리고, 읽은 지 30일 지난 알림을 지운다. */
@Service
public class NotificationCleanupService {

    private static final Logger log = LoggerFactory.getLogger(NotificationCleanupService.class);

    private final NotificationMapper notifications;

    public NotificationCleanupService(NotificationMapper notifications) {
        this.notifications = notifications;
    }

    @Scheduled(cron = "0 30 3 * * *", zone = "Asia/Seoul")
    public void daily() {
        try {
            int sent = notifications.notifyExpiringCoupons();
            int deleted = notifications.deleteOldRead();
            log.info("알림 정리: 쿠폰 만료 알림 {}건, 삭제 {}건", sent, deleted);
        } catch (RuntimeException e) {
            log.warn("알림 정리 실패: {}", e.getMessage());
        }
    }
}
