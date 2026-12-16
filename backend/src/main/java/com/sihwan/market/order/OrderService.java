package com.sihwan.market.order;

import com.sihwan.market.refund.RefundMapper;
import com.sihwan.market.notification.NotificationMapper;
import com.sihwan.market.order.OrderDtos.CreateRequest;
import com.sihwan.market.order.OrderDtos.CreatedResponse;
import com.sihwan.market.order.OrderDtos.Item;
import com.sihwan.market.order.OrderDtos.Quote;
import com.sihwan.market.order.OrderDtos.QuoteRequest;
import com.sihwan.market.order.OrderDtos.StoreQuote;
import com.sihwan.market.order.OrderDtos.Shipping;
import com.sihwan.market.member.MemberMapper;
import com.sihwan.market.product.Product;
import com.sihwan.market.product.ProductCache;
import com.sihwan.market.benefit.CouponMapper;
import com.sihwan.market.benefit.DiscountCalculator;
import com.sihwan.market.benefit.PointMapper;
import com.sihwan.market.product.ProductMapper;
import com.sihwan.market.product.ProductOption;
import com.sihwan.market.product.ProductOptionMapper;
import com.sihwan.market.product.StockReservation;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OrderService {

    private final OrderMapper orders;
    private final ProductMapper products;

    private final StockReservation reservation;
    private final TransactionTemplate tx;
    private final ShippingMapper shipping;
    private final ProductOptionMapper options;
    private final DiscountCalculator discounts;
    private final CouponMapper coupons;
    private final RefundMapper refunds;
    private final PointMapper points;
    private final NotificationMapper notifications;
    private final MemberMapper members;
    private final boolean verifyRequired;
    private final ProductCache cache;

    private record Line(Product product, ProductOption option, int quantity) {
        long unitPrice() {
            return product.price() + (option == null ? 0 : option.extraPrice());
        }
    }

    public OrderService(MemberMapper members, @Value("${app.auth.verify-required:true}") boolean verifyRequired,
                        NotificationMapper notifications, OrderMapper orders, ProductMapper products, StockReservation reservation,
                        TransactionTemplate tx, ShippingMapper shipping, ProductOptionMapper options,
                        DiscountCalculator discounts, CouponMapper coupons, PointMapper points, ProductCache cache,
                        RefundMapper refunds) {
        this.refunds = refunds;
        this.cache = cache;
        this.discounts = discounts;
        this.coupons = coupons;
        this.points = points;
        this.options = options;
        this.notifications = notifications;
        this.members = members;
        this.verifyRequired = verifyRequired;
        this.shipping = shipping;
        this.orders = orders;
        this.products = products;
        this.reservation = reservation;
        this.tx = tx;
    }

    /** 수령확인하면 환불하지 않은 수량에 실제로 낸 금액(할인 제외)의 1%를 적립한다. */
    public void receive(long buyerId, long orderId, long itemId) {
        tx.executeWithoutResult(s -> {
            orders.lockById(orderId); // 반품 환불과 겹치지 않게
            if (orders.receive(orderId, itemId) == 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "발송된 상품만 수령확인할 수 있습니다");
            }
            OrderItem item = orders.findItem(orderId, itemId).orElseThrow();
            long cash = item.amount() - item.couponShare() - item.pointShare();
            long earn = (cash - cash * refunds.completedQuantity(itemId) / item.quantity()) / 100;
            if (earn > 0 && points.claimEarn(itemId, earn) == 1) {
                points.add(buyerId, earn);
                points.record(buyerId, earn, "EARN", orderId);
                notifications.toMember(buyerId, "적립금 " + earn + "원이 적립되었습니다", "mypage");
            }
        });
    }

    /** 발송 처리와 겹치지 않게 주문 행을 잠그고 배송지를 바꾼다. */
    public void changeShipping(long orderId, OrderDtos.Shipping to) {
        tx.executeWithoutResult(s -> {
            orders.lockById(orderId);
            if (orders.updateShipping(orderId, to) == 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "발송을 시작한 주문은 배송지를 바꿀 수 없습니다");
            }
            // 결제 전 주문은 판매자가 아직 모른다
            if (!"CREATED".equals(orders.findById(orderId).orElseThrow().status())) {
                notifications.toSellersOfOrder(orderId, "배송지가 변경되었습니다 (주문 " + orderId + "번)", "sales");
            }
        });
    }

    /** 환불과 겹치지 않게 주문 행을 잠그고 발송 처리한다. */
    public void ship(long memberId, long itemId, String trackingNo) {
        long sellerId = products.findSellerId(memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "판매자 정보가 없습니다"));
        long orderId = orders.findOrderIdOfSellerItem(itemId, sellerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "주문 항목이 없습니다"));
        tx.executeWithoutResult(s -> {
            orders.lockById(orderId);
            if (orders.ship(itemId, trackingNo) == 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "발송할 수 없는 상품입니다");
            }
            notifications.toBuyerOfOrder(orderId, "상품이 발송되었습니다 (주문 " + orderId + "번)", "orders");
        });
    }

    public Quote quote(long buyerId, QuoteRequest req) {
        List<Item> items = req.items();
        Map<Long, Long> subtotals = new TreeMap<>();
        for (Item item : items) {
            Line line = line(item);
            subtotals.merge(line.product().sellerId(), line.unitPrice() * item.quantity(), Long::sum);
        }
        List<StoreQuote> stores = subtotals.entrySet().stream().map(e -> {
            var policy = shipping.findPolicy(e.getKey());
            return new StoreQuote(policy.storeName(), e.getValue(), policy.feeFor(e.getValue()), policy.freeShippingOver());
        }).toList();
        long goods = stores.stream().mapToLong(StoreQuote::subtotal).sum();
        long fees = stores.stream().mapToLong(StoreQuote::shippingFee).sum();
        var d = discounts.apply(buyerId, goods, req.memberCouponId(), req.usePoints());
        return new Quote(goods, fees, d.coupon(), d.points(), goods + fees - d.total(), stores);
    }

    private Line line(Item item) {
        Product p = onSale(item.productId());
        List<ProductOption> choices = options.findActive(p.id());
        if (choices.isEmpty() && item.optionId() == null) {
            return new Line(p, null, item.quantity());
        }
        ProductOption chosen = choices.stream().filter(o -> Long.valueOf(o.id()).equals(item.optionId())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, p.name() + ": 옵션을 다시 선택해 주세요"));
        return new Line(p, chosen, item.quantity());
    }

    private Product onSale(long productId) {
        return products.findById(productId)
                .filter(x -> "ON_SALE".equals(x.status()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "구매할 수 없는 상품입니다"));
    }

    public CreatedResponse create(long buyerId, CreateRequest req) {
        if (verifyRequired && !members.isVerified(buyerId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "이메일 인증 후 주문할 수 있습니다");
        }
        // 선착순이 끝난 상품은 DB 연결을 잡기 전에 거절한다
        for (Item item : req.items()) {
            if (reservation.isSoldOut(item.productId(), item.quantity())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "재고가 부족합니다");
            }
        }
        return tx.execute(s -> createInTx(buyerId, req));
    }

    private CreatedResponse createInTx(long buyerId, CreateRequest req) {
        // 상품 id, 옵션 id 순으로 잠그면 서로 다른 순서로 주문해도 데드락이 나지 않는다
        List<Item> items = req.items().stream().sorted(Comparator.comparingLong(Item::productId)
                .thenComparing(Item::optionId, Comparator.nullsFirst(Comparator.naturalOrder()))).toList();
        for (int i = 1; i < items.size(); i++) {
            if (items.get(i).productId() == items.get(i - 1).productId()
                    && Objects.equals(items.get(i).optionId(), items.get(i - 1).optionId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "같은 상품이 중복되었습니다");
            }
        }

        long total = 0;
        Map<Long, Long> subtotals = new TreeMap<>();
        List<Line> lines = new ArrayList<>();
        for (Item item : items) {
            Line line = line(item);
            Product p = line.product();
            if (reservation.reserve(p, item.quantity()) == StockReservation.Result.SOLD_OUT) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "재고가 부족합니다");
            }
            int updated = line.option() == null
                    ? orders.decreaseStock(p.id(), item.quantity())
                    : options.decreaseStock(line.option().id(), item.quantity());
            if (updated == 0) {
                // 예외로 트랜잭션 전체가 롤백되어 앞에서 차감한 재고도 복구된다
                throw new ResponseStatusException(HttpStatus.CONFLICT, "재고가 부족합니다");
            }
            cache.evictDetailAfterCommit(p.id()); // 재고가 바뀌었으니 상세 화면의 재고도 바로 갱신
            total += line.unitPrice() * item.quantity();
            subtotals.merge(p.sellerId(), line.unitPrice() * item.quantity(), Long::sum);
            lines.add(line);
        }
        Map<Long, Long> fees = new TreeMap<>();
        subtotals.forEach((sellerId, subtotal) -> {
            long fee = shipping.findPolicy(sellerId).feeFor(subtotal);
            if (fee > 0) {
                fees.put(sellerId, fee);
            }
        });
        var discount = discounts.apply(buyerId, total, req.memberCouponId(), req.usePoints());
        total += fees.values().stream().mapToLong(Long::longValue).sum() - discount.total();

        Shipping to = req.shipping();
        long orderId = orders.insertOrder(buyerId, total, to == null ? null : to.recipient(),
                to == null ? null : to.phone(), to == null ? null : to.address(), discount.coupon(), discount.points());
        List<Long> amounts = lines.stream().map(l -> l.unitPrice() * l.quantity()).toList();
        long[] couponShares = DiscountCalculator.allocate(discount.coupon(), amounts);
        long[] pointShares = DiscountCalculator.allocate(discount.points(), amounts);
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            Product p = line.product();
            ProductOption option = line.option();
            orders.insertItem(orderId, p.id(), p.sellerId(), line.unitPrice(), line.quantity(), amounts.get(i),
                    option == null ? null : option.id(), option == null ? null : option.name(),
                    couponShares[i], pointShares[i], p.name());
        }
        if (req.memberCouponId() != null && coupons.markUsed(req.memberCouponId(), buyerId, orderId) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 사용한 쿠폰입니다");
        }
        if (discount.points() > 0) {
            if (points.spend(buyerId, discount.points()) == 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "적립금이 부족합니다");
            }
            points.record(buyerId, -discount.points(), "USE", orderId);
        }
        fees.forEach((sellerId, fee) -> shipping.insertOrderShipping(orderId, sellerId, fee));
        return new CreatedResponse(orderId, total);
    }
}
