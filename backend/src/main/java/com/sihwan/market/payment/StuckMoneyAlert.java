package com.sihwan.market.payment;

import com.sihwan.market.notification.NotificationMapper;
import com.sihwan.market.refund.RefundMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 자동 복구(환불 복구, 취소 재시도)로도 오래 안 풀린 결제·환불을 관리자에게 알린다.
 * 사람이 PortOne에서 직접 확인해야 하는 건이다. 같은 알림은 6시간에 한 번만 보낸다.
 */
@Service
public class StuckMoneyAlert {

    static final String PREFIX = "결제·환불 처리가 멈춘 건이";
    private static final Logger log = LoggerFactory.getLogger(StuckMoneyAlert.class);

    private final RefundMapper refunds;
    private final PaymentMapper payments;
    private final NotificationMapper notifications;
    private final int alertAfterMinutes;

    public StuckMoneyAlert(RefundMapper refunds, PaymentMapper payments, NotificationMapper notifications,
                           @Value("${app.payment.stuck-alert-after-minutes}") int alertAfterMinutes) {
        this.refunds = refunds;
        this.payments = payments;
        this.notifications = notifications;
        this.alertAfterMinutes = alertAfterMinutes;
    }

    @Scheduled(fixedDelayString = "${app.payment.stuck-alert-check-ms}")
    public void checkScheduled() {
        check(alertAfterMinutes);
    }

    /** 멈춘 건 수를 돌려준다. 있으면 관리자에게 알림을 보낸다. */
    public int check(int minutes) {
        int refundCount = refunds.countStuck(minutes);
        int cancelCount = payments.countStuckCancels(minutes);
        int total = refundCount + cancelCount;
        if (total > 0) {
            log.warn("멈춘 결제·환불: 환불 {}건, 결제 취소 {}건 ({}분 넘게)", refundCount, cancelCount, minutes);
            notifications.toAdminsOnce(PREFIX, PREFIX + " 있습니다 (환불 " + refundCount + "건, 결제 취소 " + cancelCount
                    + "건). PortOne에서 직접 확인해 주세요.", "admin-refunds", 6);
        }
        return total;
    }
}
