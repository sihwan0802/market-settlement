package com.sihwan.market.refund;

import com.sihwan.market.notification.NotificationMapper;
import com.sihwan.market.benefit.PointMapper;
import com.sihwan.market.order.Order;
import com.sihwan.market.order.OrderItem;
import com.sihwan.market.order.OrderMapper;
import com.sihwan.market.order.ShippingMapper;
import com.sihwan.market.payment.Payment;
import com.sihwan.market.payment.PaymentMapper;
import com.sihwan.market.payment.PortOneClient;
import com.sihwan.market.product.ProductMapper;
import com.sihwan.market.product.StockReservation;
import com.sihwan.market.refund.RefundDtos.RefundRequest;
import com.sihwan.market.refund.RefundDtos.RefundResponse;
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

    private record Accepted(long id, long amount) {}

    public RefundService(OrderMapper orders, PaymentMapper payments, RefundMapper refunds,
                         PortOneClient portOne, TransactionTemplate tx, StockReservation reservation,
                         ShippingMapper shipping, ReturnMapper returns,
                         PointMapper points, NotificationMapper notifications,
                         ProductMapper products) {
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
        return execute(item, reason, 0, false, () -> {
            if (!"READY".equals(orders.findItem(orderId, item.id()).orElseThrow().deliveryStatus())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "발송된 상품은 반품을 신청해 주세요");
            }
        });
    }

    /** 판매자가 품절 등으로 발송 전에 돌려주는 환불. 자기 가게의 항목만 된다. */
    public RefundResponse refundBySeller(long memberId, long itemId, String reason) {
        long sellerId = products.findSellerId(memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "판매자 정보가 없습니다"));
        long orderId = orders.findOrderIdOfSellerItem(itemId, sellerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "주문 항목이 없습니다"));
        Order order = orders.findById(orderId).orElseThrow();
        if (!"PAID".equals(order.status()) && !"PARTIAL_REFUNDED".equals(order.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "환불할 수 없는 주문 상태입니다");
        }
        OrderItem item = orders.findItem(orderId, itemId).orElseThrow();
        return execute(item, reason, 0, true, () -> {
            if (!"READY".equals(orders.findItem(orderId, itemId).orElseThrow().deliveryStatus())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "발송한 상품은 환불할 수 없습니다");
            }
        });
    }

    /** 반품 상품 회수를 확인한 환불. 반품 배송비만큼 덜 돌려준다. */
    RefundResponse refundReturned(OrderItem item, long returnFee) {
        return execute(item, "반품 회수 확인", returnFee, false, () -> {
            if (!returns.hasOpen(item.id())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 처리한 신청입니다");
            }
        });
    }

    /** check는 주문 행을 잠근 상태에서 부른다. */
    private RefundResponse execute(OrderItem item, String reason, long returnFee, boolean bySeller, Runnable check) {
        long orderId = item.orderId();
        Payment payment = payments.findPaidByOrderId(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "환불할 결제가 없습니다"));

        Accepted accepted;
        try {
            // 발송 처리와 겹치지 않게 주문 행을 잠그고 배송 상태를 확인한 뒤 환불을 접수한다
            accepted = tx.execute(s -> {
                orders.lockById(orderId);
                check.run();
                long outbound = shippingToReturn(item.id());
                // 쿠폰·적립금으로 할인받은 몫은 현금으로 돌려주지 않는다 (적립금은 아래에서 돌려준다)
                long discount = item.couponShare() + item.pointShare();
                long paid = item.amount() - discount;
                // 환불액은 0보다 커야 해서, 반품 배송비가 더 크면 1원은 남긴다
                long charged = Math.min(returnFee, paid + outbound - 1);
                long fee = outbound - charged; // 음수면 판매자가 받는 반품 배송비 (수수료 없음)
                long amount = paid + fee;
                return new Accepted(refunds.insertRequested(payment.id(), item.id(), amount, fee, discount, reason, bySeller), amount);
            });
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 환불 처리된 항목입니다");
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
    private long shippingToReturn(long itemId) {
        Long fee = shipping.findFeeOfItem(itemId);
        if (fee == null) {
            return 0;
        }
        // 결과를 모르는 환불이 있으면 마지막인지 정할 수 없다
        if (shipping.hasSiblingRefundInProgress(itemId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "같은 가게 상품의 환불이 처리 중입니다. 잠시 후 다시 시도해 주세요");
        }
        return shipping.countSiblingsNotRefunded(itemId) == 0 ? fee : 0;
    }

    /** 취소가 확인된 환불을 반영한다. 이미 처리된 환불이면 아무것도 하지 않고 null (재고가 두 번 늘지 않게). */
    String complete(long refundId, long orderId, long paymentId, OrderItem item) {
        return tx.execute(s -> {
            orders.lockById(orderId);
            if (refunds.markCompleted(refundId) == 0) {
                return null;
            }
            boolean bySeller = refunds.isBySeller(refundId);
            if (!bySeller && !returns.isReturningDefect(item.id())) {
                if (item.optionId() == null) {
                    orders.increaseStock(item.productId(), item.quantity());
                } else {
                    orders.increaseOptionStock(item.optionId(), item.quantity());
                }
            }
            returns.completeByItem(item.id()); // 복구 배치로 끝난 환불도 신청을 닫는다
            long buyerId = orders.findById(orderId).orElseThrow().buyerId();
            if (item.pointShare() > 0) {
                points.add(buyerId, item.pointShare());
                points.record(buyerId, item.pointShare(), "RESTORE", orderId);
            }
            long earned = points.earnedOf(item.id());
            if (earned > 0) {
                points.take(buyerId, earned);
                points.record(buyerId, -earned, "REVOKE", orderId);
            }
            notifications.toMember(buyerId,
                    (bySeller ? "판매자 사정으로 환불되었습니다" : "환불이 완료되었습니다") + " (주문 " + orderId + "번)", "orders");
            reservation.invalidateAfterCommit(item.productId());
            boolean all = refunds.countCompleted(orderId) >= orders.countItems(orderId);
            String status = all ? "REFUNDED" : "PARTIAL_REFUNDED";
            orders.updateRefundStatus(orderId, status);
            if (all) {
                payments.markCanceled(paymentId);
            }
            return status;
        });
    }
}
