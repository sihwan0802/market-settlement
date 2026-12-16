package com.sihwan.market.refund;

import com.sihwan.market.notification.NotificationMapper;
import com.sihwan.market.order.OrderItem;
import com.sihwan.market.order.OrderMapper;
import com.sihwan.market.product.ProductOptionMapper;
import com.sihwan.market.product.StockReservation;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/** 발송된 상품의 반품(회수 확인 후 환불)과 교환(같은 상품 재발송). */
@Service
public class ReturnService {

    private final ReturnMapper returns;
    private final OrderMapper orders;
    private final ProductOptionMapper options;
    private final StockReservation reservation;
    private final RefundService refunds;
    private final TransactionTemplate tx;
    private final NotificationMapper notifications;

    public ReturnService(NotificationMapper notifications, ReturnMapper returns, OrderMapper orders, ProductOptionMapper options,
                         StockReservation reservation, RefundService refunds, TransactionTemplate tx) {
        this.returns = returns;
        this.notifications = notifications;
        this.orders = orders;
        this.options = options;
        this.reservation = reservation;
        this.refunds = refunds;
        this.tx = tx;
    }

    public void request(long orderId, long itemId, ReturnDtos.Request req) {
        // 돈을 따로 받을 수 없어서 단순변심 교환은 받지 않는다 (반품 후 다시 주문)
        if ("EXCHANGE".equals(req.type()) && "CHANGE_OF_MIND".equals(req.reason())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "단순변심은 교환할 수 없습니다. 반품 후 다시 주문해 주세요");
        }
        Integer quantity = "EXCHANGE".equals(req.type()) ? null : req.quantity();
        try {
            tx.executeWithoutResult(t -> {
                locked(orderId, () -> returns.insert(orderId, itemId, req.type(), req.reason(), req.detail().strip(), quantity),
                        "반품·교환을 신청할 수 없는 상품입니다 (수령확인 후 7일까지)");
                notifications.toSellerOfItem(itemId, "반품·교환 신청이 들어왔습니다 (주문 " + orderId + "번)", "returns");
            });
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 신청한 상품입니다");
        }
    }

    public void cancel(long orderId, long itemId) {
        orders.findItem(orderId, itemId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "주문 항목이 없습니다"));
        locked(orderId, () -> returns.cancel(itemId), "취소할 수 있는 신청이 없습니다");
    }

    public void reject(long memberId, long id, String reply) {
        reject(find(memberId, id), id, reply);
    }

    public void rejectByAdmin(long id, String reply) {
        reject(findSuspended(id), id, reply);
    }

    /** 정지된 판매자는 새 상품을 보낼 수 없어서 교환도 환불로 끝낸다. */
    public void refundByAdmin(long id) {
        var open = findSuspended(id);
        OrderItem item = orders.findItem(open.orderId(), open.itemId()).orElseThrow();
        refunds.refundReturned(item, open.quantity(), open.returnFee());
        if ("EXCHANGE".equals(open.type())) {
            notifications.toBuyerOfOrder(open.orderId(), "판매자 사정으로 교환 대신 환불되었습니다 (주문 " + open.orderId() + "번)", "orders");
        }
    }

    private void reject(ReturnMapper.Open open, long id, String reply) {
        tx.executeWithoutResult(t -> {
            locked(open.orderId(), () -> returns.reject(id, reply.strip()), "거절할 수 없는 신청입니다");
            notifications.toBuyerOfOrder(open.orderId(), "반품·교환 신청이 거절되었습니다 (주문 " + open.orderId() + "번)", "orders");
        });
    }

    /** 판매자가 물건을 받았다. 반품이면 환불하고, 교환이면 다시 보낸다. */
    public void complete(long memberId, long id, String trackingNo) {
        var open = find(memberId, id);
        OrderItem item = orders.findItem(open.orderId(), open.itemId()).orElseThrow();
        if ("RETURN".equals(open.type())) {
            refunds.refundReturned(item, open.quantity(), open.returnFee());
            return;
        }
        tx.executeWithoutResult(s -> {
            orders.lockById(open.orderId());
            if (!returns.hasOpen(item.id())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 처리한 신청입니다");
            }
            // 불량품 대신 새 상품이 하나 더 나간다. 오배송은 주문한 상품이 아직 창고에 있다
            if ("DEFECT".equals(open.reason())) {
                int updated = item.optionId() == null
                        ? orders.decreaseStock(item.productId(), open.quantity())
                        : options.decreaseStock(item.optionId(), open.quantity());
                if (updated == 0) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "교환할 재고가 부족합니다");
                }
                reservation.invalidateAfterCommit(item.productId());
            }
            returns.reship(item.id(), trackingNo);
            returns.completeByItem(item.id());
            notifications.toBuyerOfOrder(open.orderId(), "교환 상품이 재발송되었습니다 (주문 " + open.orderId() + "번)", "orders");
        });
    }

    private ReturnMapper.Open find(long memberId, long id) {
        return returns.findOfSeller(id, memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "신청이 없습니다"));
    }

    private ReturnMapper.Open findSuspended(long id) {
        return returns.findOfSuspendedSeller(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "정지된 판매자의 신청이 아닙니다"));
    }

    // 환불 접수와 겹치지 않게 주문 행을 잠근다. 바뀐 행이 없으면 409
    private void locked(long orderId, java.util.function.IntSupplier update, String message) {
        tx.executeWithoutResult(s -> {
            orders.lockById(orderId);
            if (update.getAsInt() == 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, message);
            }
        });
    }
}
