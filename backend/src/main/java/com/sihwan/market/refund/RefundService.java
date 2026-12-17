package com.sihwan.market.refund;

import com.sihwan.market.notification.NotificationMapper;
import com.sihwan.market.benefit.CouponMapper;
import com.sihwan.market.benefit.PointMapper;
import com.sihwan.market.order.Order;
import com.sihwan.market.order.OrderItem;
import com.sihwan.market.order.OrderMapper;
import com.sihwan.market.order.ShippingMapper;
import com.sihwan.market.payment.Payment;
import com.sihwan.market.payment.PaymentMapper;
import com.sihwan.market.payment.PortOneClient;
import com.sihwan.market.payment.PortOnePayment;
import com.sihwan.market.payment.ReconciliationMapper;
import com.sihwan.market.product.ProductMapper;
import com.sihwan.market.product.StockReservation;
import com.sihwan.market.refund.RefundDtos.PreviewResponse;
import com.sihwan.market.refund.RefundDtos.RefundRequest;
import com.sihwan.market.refund.RefundDtos.RefundResponse;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RefundService {

    private static final String DEFAULT_REASON = "구매자 환불 요청";

    private final OrderMapper orders;
    private final PaymentMapper payments;
    private final RefundMapper refunds;
    private final PortOneClient portOne;
    private final TransactionTemplate tx;
    private final StockReservation reservation;
    private final ShippingMapper shipping;
    private final ReturnMapper returns;
    private final PointMapper points;
    private final NotificationMapper notifications;

    private final ProductMapper products;

    private final CouponMapper coupons;

    private final ReconciliationMapper reconciliation;

    private record Accepted(long id, long amount) {}

    public RefundService(OrderMapper orders, PaymentMapper payments, RefundMapper refunds,
                         PortOneClient portOne, TransactionTemplate tx, StockReservation reservation,
                         ShippingMapper shipping, ReturnMapper returns,
                         PointMapper points, NotificationMapper notifications,
                         ProductMapper products, CouponMapper coupons, ReconciliationMapper reconciliation) {
        this.reconciliation = reconciliation;
        this.coupons = coupons;
        this.products = products;
        this.notifications = notifications;
        this.points = points;
        this.returns = returns;
        this.shipping = shipping;
        this.reservation = reservation;
        this.orders = orders;
        this.payments = payments;
        this.refunds = refunds;
        this.portOne = portOne;
        this.tx = tx;
    }

    public RefundResponse refund(long buyerId, long orderId, RefundRequest req) {
        Order order = orders.findById(orderId)
                .filter(o -> o.buyerId() == buyerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "주문이 없습니다"));
        if (!"PAID".equals(order.status()) && !"PARTIAL_REFUNDED".equals(order.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "환불할 수 없는 주문 상태입니다");
        }
        OrderItem item = orders.findItem(orderId, req.orderItemId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "주문 항목이 없습니다"));
        String reason = req.reason() == null || req.reason().isBlank() ? DEFAULT_REASON : req.reason();
        return execute(item, req.quantity(), reason, 0, false, () -> {
            if (!"READY".equals(orders.findItem(orderId, item.id()).orElseThrow().deliveryStatus())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "발송된 상품은 반품을 신청해 주세요");
            }
        });
    }

    /** 고른 상품을 차례로 환불하면 돌려받을 금액. 아무것도 바꾸지 않는다. */
    public PreviewResponse preview(long buyerId, long orderId, List<RefundRequest> lines, boolean chargeReturnFee) {
        orders.findById(orderId)
                .filter(o -> o.buyerId() == buyerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "주문이 없습니다"));
        long cash = 0;
        long points = 0;
        Set<Long> emptied = new HashSet<>(); // 남은 수량 전부를 고른 항목
        Map<Long, Long> paid = new HashMap<>();
        Map<Long, Integer> quantities = lines.stream().collect(Collectors.toMap(
                RefundRequest::orderItemId, l -> l.quantity() == null ? Integer.MAX_VALUE : l.quantity(), (a, b) -> b));
        for (var line : quantities.entrySet()) {
            OrderItem item = orders.findItem(orderId, line.getKey())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "주문 항목이 없습니다"));
            int done = refunds.refundedQuantity(item.id());
            int n = Math.min(line.getValue(), item.quantity() - done);
            paid.put(item.id(), share(item.amount() - item.couponShare() - item.pointShare(), done, n, item.quantity()));
            cash += paid.get(item.id());
            points += share(item.pointShare(), done, n, item.quantity());
            if (n > 0 && n == item.quantity() - done) {
                emptied.add(item.id());
            }
        }
        long fee = 0;
        for (long itemId : emptied) {
            List<Long> others = shipping.findSiblingsNotRefunded(itemId);
            // 가게마다 한 번만 더하려고, 함께 비우는 항목 중 id가 가장 큰 것에서 더한다
            if (emptied.containsAll(others) && others.stream().allMatch(other -> other < itemId)) {
                Long outbound = shipping.findFeeOfItem(itemId);
                if (outbound != null) {
                    fee += outbound;
                    paid.merge(itemId, outbound, Long::sum);
                }
            }
        }
        // 반품 배송비는 신청(상품)마다 빠지고, 실제 환불처럼 1원은 남긴다
        long returnFee = 0;
        if (chargeReturnFee) {
            for (var line : paid.entrySet()) {
                returnFee += Math.max(0, Math.min(shipping.findFeeOfSeller(line.getKey()), line.getValue() - 1));
            }
        }
        return new PreviewResponse(cash + fee - returnFee, fee, returnFee, points);
    }

    /** 판매자가 품절 등으로 발송 전에 돌려주는 환불. 자기 가게의 항목만 된다. */
    public RefundResponse refundBySeller(long memberId, long itemId, Integer quantity, String reason) {
        long sellerId = products.findSellerId(memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "판매자 정보가 없습니다"));
        long orderId = orders.findOrderIdOfSellerItem(itemId, sellerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "주문 항목이 없습니다"));
        Order order = orders.findById(orderId).orElseThrow();
        if (!"PAID".equals(order.status()) && !"PARTIAL_REFUNDED".equals(order.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "환불할 수 없는 주문 상태입니다");
        }
        OrderItem item = orders.findItem(orderId, itemId).orElseThrow();
        return execute(item, quantity, reason, 0, true, () -> {
            if (!"READY".equals(orders.findItem(orderId, itemId).orElseThrow().deliveryStatus())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "발송한 상품은 환불할 수 없습니다");
            }
        });
    }

    /** 반품 상품 회수를 확인한 환불. 신청한 수량을 돌려주고 반품 배송비만큼 덜 돌려준다. */
    RefundResponse refundReturned(OrderItem item, int quantity, long returnFee) {
        return execute(item, quantity, "반품 회수 확인", returnFee, false, () -> {
            if (!returns.hasOpen(item.id())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 처리한 신청입니다");
            }
        });
    }

    /** 전체 수량 중 done개를 환불한 뒤 n개를 더 환불할 때의 몫. 누적으로 나눠서 마지막에 1원도 남지 않는다. */
    private static long share(long total, int done, int n, int quantity) {
        return total * (done + n) / quantity - total * done / quantity;
    }

    /** quantity가 null이면 남은 수량 전체. check는 주문 행을 잠근 상태에서 부른다. */
    private RefundResponse execute(OrderItem item, Integer quantity, String reason, long returnFee, boolean bySeller, Runnable check) {
        long orderId = item.orderId();
        Payment payment = payments.findPaidByOrderId(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "환불할 결제가 없습니다"));

        Accepted accepted;
        try {
            // 발송 처리와 겹치지 않게 주문 행을 잠그고 배송 상태를 확인한 뒤 환불을 접수한다
            accepted = tx.execute(s -> {
                orders.lockById(orderId);
                check.run();
                int done = refunds.refundedQuantity(item.id());
                int remaining = item.quantity() - done;
                if (remaining <= 0) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 환불 처리된 항목입니다");
                }
                int n = quantity == null ? remaining : quantity;
                if (n > remaining) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "남은 수량(" + remaining + "개)보다 많이 환불할 수 없습니다");
                }
                long outbound = shippingToReturn(item.id(), n == remaining);
                // 쿠폰·적립금으로 할인받은 몫은 현금으로 돌려주지 않는다 (적립금은 아래에서 돌려준다)
                long discount = share(item.couponShare(), done, n, item.quantity())
                        + share(item.pointShare(), done, n, item.quantity());
                long paid = share(item.amount() - item.couponShare() - item.pointShare(), done, n, item.quantity());
                // 환불액은 0보다 커야 해서, 반품 배송비가 더 크면 1원은 남긴다
                long charged = Math.min(returnFee, paid + outbound - 1);
                long fee = outbound - charged; // 음수면 판매자가 받는 반품 배송비 (수수료 없음)
                long amount = paid + fee;
                return new Accepted(refunds.insertRequested(payment.id(), item.id(), amount, fee, discount, reason, bySeller, n), amount);
            });
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이전 환불이 처리 중입니다. 잠시 후 다시 시도해 주세요");
        }

        long refundId = accepted.id();
        try {
            portOne.cancel(payment.portonePaymentId(), accepted.amount(), reason);
        } catch (ResponseStatusException e) {
            // 거절(409)은 취소되지 않은 것이 확실하다. 서버 오류, 시간 초과는 취소됐는지 모르므로
            // REQUESTED로 두고 복구 배치가 PortOne 상태를 보고 정리한다 (실패로 적으면 재시도로 이중 환불될 수 있다)
            if (e.getStatusCode() == HttpStatus.CONFLICT) {
                refunds.markFailed(refundId);
            }
            throw e;
        }

        String orderStatus = complete(refundId, orderId, payment.id(), item);
        if (orderStatus == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 환불 처리된 항목입니다");
        }
        return new RefundResponse(refundId, orderStatus);
    }

    /** 그 가게 상품이 모두 환불될 때, 마지막 환불에 배송비를 얹는다. 주문 행을 잠근 상태에서 부른다. */
    private long shippingToReturn(long itemId, boolean completesItem) {
        Long fee = shipping.findFeeOfItem(itemId);
        if (fee == null) {
            return 0;
        }
        // 결과를 모르는 환불이 있으면 마지막인지 정할 수 없다
        if (shipping.hasSiblingRefundInProgress(itemId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "같은 가게 상품의 환불이 처리 중입니다. 잠시 후 다시 시도해 주세요");
        }
        return completesItem && shipping.findSiblingsNotRefunded(itemId).isEmpty() ? fee : 0;
    }

    /**
     * PortOne 콘솔에서 전액 취소한 결제를 DB에 반영한다. 다시 취소하지 않고, 남은 항목마다 완료된 환불을 만든다.
     * 발송 전 항목만 재고를 되돌린다. 일부 취소는 금액만으로 어느 상품인지 알 수 없어 반영하지 않는다.
     */
    public void reflectConsoleCancel(long mismatchId, long adminId) {
        long orderId = reconciliation.findOpenCancelledOrder(mismatchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "열린 취소 금액 불일치가 아닙니다"));
        Payment payment = payments.findPaidByOrderId(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "이미 취소 처리된 결제입니다"));
        PortOnePayment pg = portOne.get(payment.portonePaymentId());
        if (pg.amount().cancelled() != payment.amount()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "전액 취소된 결제만 반영할 수 있습니다. 일부 취소는 확인 완료로 닫아 주세요");
        }
        record Made(long refundId, OrderItem item, boolean restock) {}
        List<Made> made = tx.execute(s -> {
            orders.lockById(orderId);
            var sum = reconciliation.findRefunded(payment.id());
            if (sum.busy()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "처리 중인 환불이 있습니다. 잠시 후 다시 시도해 주세요");
            }
            List<Made> list = new java.util.ArrayList<>();
            long total = 0;
            for (OrderItem item : orders.findItemsOf(orderId)) {
                int done = refunds.refundedQuantity(item.id());
                int n = item.quantity() - done;
                if (n <= 0) {
                    continue;
                }
                Long outbound = shipping.findSiblingsNotRefunded(item.id()).stream().allMatch(o -> o < item.id())
                        ? shipping.findFeeOfItem(item.id()) : null;
                long fee = outbound == null ? 0 : outbound;
                long discount = share(item.couponShare(), done, n, item.quantity()) + share(item.pointShare(), done, n, item.quantity());
                long amount = share(item.amount() - item.couponShare() - item.pointShare(), done, n, item.quantity()) + fee;
                total += amount;
                long id = refunds.insertRequested(payment.id(), item.id(), amount, fee, discount, "PG 콘솔 취소 반영", false, n);
                list.add(new Made(id, item, "READY".equals(item.deliveryStatus())));
            }
            long gap = payment.amount() - sum.refunded() - total; // 앞선 환불에서 반품 배송비를 덜 돌려준 몫
            if (list.isEmpty() || gap != 0 && !refunds.addAmount(list.get(list.size() - 1).refundId(), gap)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "취소 금액을 항목에 나눌 수 없어 반영할 수 없습니다");
            }
            return list;
        });
        for (Made m : made) {
            complete(m.refundId(), orderId, payment.id(), m.item(), m.restock());
        }
        reconciliation.resolve(mismatchId, adminId, "PG 콘솔 취소를 DB에 반영");
    }

    /** 취소가 확인된 환불을 반영한다. 이미 처리된 환불이면 아무것도 하지 않고 null (재고가 두 번 늘지 않게). */
    String complete(long refundId, long orderId, long paymentId, OrderItem item) {
        return complete(refundId, orderId, paymentId, item, true);
    }

    /** restock이 false면 재고를 되돌리지 않는다 (이미 발송한 상품). */
    private String complete(long refundId, long orderId, long paymentId, OrderItem item, boolean restock) {
        return tx.execute(s -> {
            orders.lockById(orderId);
            if (refunds.markCompleted(refundId) == 0) {
                return null;
            }
            RefundMapper.Line line = refunds.findLine(refundId);
            boolean bySeller = line.bySeller();
            if (restock && !bySeller && !returns.isReturningDefect(item.id())) {
                if (item.optionId() == null) {
                    orders.increaseStock(item.productId(), line.quantity());
                } else {
                    orders.increaseOptionStock(item.optionId(), line.quantity());
                }
            }
            returns.completeByItem(item.id()); // 복구 배치로 끝난 환불도 신청을 닫는다
            long buyerId = orders.findById(orderId).orElseThrow().buyerId();
            int done = refunds.completedQuantity(item.id()) - line.quantity(); // 이번 환불 전까지
            long restored = share(item.pointShare(), done, line.quantity(), item.quantity());
            if (restored > 0) {
                points.add(buyerId, restored);
                points.record(buyerId, restored, "RESTORE", orderId);
            }
            long earned = points.earnedOf(item.id());
            // 남는 수량의 몫은 그대로 둔다
            int held = item.quantity() - done;
            long revoked = earned - earned * (held - line.quantity()) / held;
            if (revoked > 0) {
                points.reduceEarned(item.id(), revoked);
                points.take(buyerId, revoked);
                points.record(buyerId, -revoked, "REVOKE", orderId);
            }
            notifications.toMember(buyerId,
                    (bySeller ? "판매자 사정으로 환불되었습니다" : "환불이 완료되었습니다") + " (주문 " + orderId + "번)", "orders");
            reservation.invalidateAfterCommit(item.productId());
            boolean all = refunds.isFullyRefunded(orderId);
            String status = all ? "REFUNDED" : "PARTIAL_REFUNDED";
            orders.updateRefundStatus(orderId, status);
            if (all) {
                payments.markCanceled(paymentId);
                coupons.restoreByOrder(orderId); // 주문 전체가 환불되면 쿠폰을 다시 쓸 수 있다
            }
            return status;
        });
    }
}
