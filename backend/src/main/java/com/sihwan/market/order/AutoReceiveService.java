package com.sihwan.market.order;

import com.sihwan.market.notification.NotificationMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** 발송 후 7일이 지나도록 수령확인이 없으면 대신 확인한다. 적립과 반품 기한(7일)이 그때부터 시작된다. */
@Service
public class AutoReceiveService {

    private static final Logger log = LoggerFactory.getLogger(AutoReceiveService.class);

    private final OrderMapper orders;
    private final OrderService service;
    private final NotificationMapper notifications;

    public AutoReceiveService(OrderMapper orders, OrderService service, NotificationMapper notifications) {
        this.orders = orders;
        this.service = service;
        this.notifications = notifications;
    }

    @Scheduled(cron = "0 0 4 * * *", zone = "Asia/Seoul")
    public void receiveOverdue() {
        for (var item : orders.findUnconfirmed()) {
            try {
                service.receive(item.buyerId(), item.orderId(), item.itemId());
                notifications.toBuyerOfOrder(item.orderId(),
                        "발송 후 7일이 지나 자동 수령확인되었습니다 (주문 " + item.orderId() + "번)", "orders");
            } catch (RuntimeException e) {
                // 그사이 구매자가 확인했을 수 있다. 한 건이 실패해도 나머지는 계속한다
                log.warn("자동 수령확인 실패 (주문 항목 {}): {}", item.itemId(), e.getMessage());
            }
        }
    }
}
