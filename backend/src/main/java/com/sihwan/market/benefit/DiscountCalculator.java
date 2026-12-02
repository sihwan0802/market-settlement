package com.sihwan.market.benefit;

import com.sihwan.market.benefit.CouponMapper.MyCoupon;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** 쿠폰과 적립금 할인. 주문 전 금액 보기와 주문이 같은 계산을 쓴다. */
@Component
public class DiscountCalculator {

    public record Discount(long coupon, long points) {
        public long total() {
            return coupon + points;
        }
    }

    public static final Discount NONE = new Discount(0, 0);

    private final CouponMapper coupons;
    private final PointMapper points;

    public DiscountCalculator(CouponMapper coupons, PointMapper points) {
        this.coupons = coupons;
        this.points = points;
    }

    /** goods는 배송비를 뺀 상품 금액. 할인은 상품 금액의 절반까지만 받는다. */
    public Discount apply(long buyerId, long goods, Long memberCouponId, Long usePoints) {
        long cap = goods / 2;
        long coupon = 0;
        if (memberCouponId != null) {
            MyCoupon c = coupons.findUsableOne(buyerId, memberCouponId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "사용할 수 없는 쿠폰입니다"));
            if (goods < c.minOrderAmount()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "최소 주문금액을 채우지 못했습니다");
            }
            long raw = "FIXED".equals(c.discountType()) ? c.value() : goods * c.value() / 100;
            if ("PERCENT".equals(c.discountType()) && c.maxDiscount() > 0) {
                raw = Math.min(raw, c.maxDiscount());
            }
            coupon = Math.min(raw, cap);
        }
        long point = 0;
        long want = usePoints == null ? 0 : usePoints;
        if (want > 0) {
            if (want > this.points.balance(buyerId)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "적립금이 부족합니다");
            }
            point = Math.min(want, cap - coupon);
        }
        return new Discount(coupon, point);
    }

    /** total을 금액 비율대로 나눈다. 남는 몇 원은 앞 항목부터 1원씩 얹되 항목 금액을 넘기지 않는다. */
    public static long[] allocate(long total, List<Long> amounts) {
        long sum = amounts.stream().mapToLong(Long::longValue).sum();
        long[] shares = new long[amounts.size()];
        long given = 0;
        for (int i = 0; i < shares.length && sum > 0; i++) {
            shares[i] = total * amounts.get(i) / sum;
            given += shares[i];
        }
        for (int i = 0; i < shares.length && given < total; i++) {
            if (shares[i] + 1 < amounts.get(i)) {
                shares[i]++;
                given++;
            }
        }
        return shares;
    }
}
