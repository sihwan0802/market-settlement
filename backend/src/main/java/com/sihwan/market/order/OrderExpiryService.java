package com.sihwan.market.order;

import com.sihwan.market.benefit.CouponMapper;
import com.sihwan.market.benefit.PointMapper;
import com.sihwan.market.product.ProductCache;
import com.sihwan.market.product.StockReservation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class OrderExpiryService {

    private final OrderMapper orders;
    private final TransactionTemplate tx;
    private final int expireMinutes;
    private final int flashExpireMinutes;

    private final StockReservation reservation;
    private final CouponMapper coupons;
    private final PointMapper points;
    private final ProductCache cache;

    public OrderExpiryService(OrderMapper orders, TransactionTemplate tx, StockReservation reservation,
                              CouponMapper coupons, PointMapper points, ProductCache cache,
                              @Value("${app.order.expire-minutes}") int expireMinutes,
                              @Value("${app.order.flash-expire-minutes}") int flashExpireMinutes) {
        this.flashExpireMinutes = flashExpireMinutes;
        this.cache = cache;
        this.coupons = coupons;
        this.points = points;
        this.reservation = reservation;
        this.orders = orders;
        this.tx = tx;
        this.expireMinutes = expireMinutes;
    }

    @Scheduled(fixedDelayString = "${app.order.expire-check-ms}")
    public void expireScheduled() {
        expire(expireMinutes);
    }

    /** 결제대기 주문을 취소하고 재고를 돌려놓는다. 이미 결제됐거나 취소된 주문이면 false. */
    public boolean cancel(long id) {
        return Boolean.TRUE.equals(tx.execute(s -> {
            if (orders.cancel(id) == 0) {
                return false;
            }
            orders.restoreStock(id);
            orders.restoreOptionStock(id);
            coupons.restoreByOrder(id);
            points.recordRestoreUnpaid(id); // 잔액을 올리기 전에, 기록할 금액이 남아 있을 때
            points.restoreUnpaid(id);
            orders.findProductIds(id).forEach(productId -> {
                reservation.invalidateAfterCommit(productId);
                cache.evictDetailAfterCommit(productId);
            });
            return true;
        }));
    }

    public int expire(int minutes) {
        int canceled = 0;
        for (long id : orders.findExpiredIds(minutes, Math.min(minutes, flashExpireMinutes))) {
            if (cancel(id)) {
                canceled++;
            }
        }
        return canceled;
    }
}
