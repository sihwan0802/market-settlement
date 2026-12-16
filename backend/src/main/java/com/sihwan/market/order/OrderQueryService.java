package com.sihwan.market.order;

import com.sihwan.market.order.OrderDtos.ItemRow;
import com.sihwan.market.order.OrderDtos.ItemView;
import com.sihwan.market.order.OrderDtos.OrderRow;
import com.sihwan.market.order.OrderDtos.OrderView;
import com.sihwan.market.order.OrderDtos.SellerLine;
import com.sihwan.market.product.ProductMapper;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OrderQueryService {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final OrderMapper orders;
    private final ProductMapper products;

    public OrderQueryService(OrderMapper orders, ProductMapper products) {
        this.orders = orders;
        this.products = products;
    }

    /** 이전 목록의 마지막 주문(beforeAt, beforeId) 다음부터 준다. 둘 다 비면 처음부터 */
    public List<OrderView> myOrders(long buyerId, int size, OffsetDateTime beforeAt, Long beforeId) {
        if ((beforeAt == null) != (beforeId == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "beforeAt과 beforeId는 함께 보내야 합니다");
        }
        return withItems(orders.findByBuyer(buyerId, clampSize(size), beforeAt, beforeId));
    }

    public OrderView myOrder(long buyerId, long orderId) {
        OrderRow row = orders.findOneByBuyer(orderId, buyerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "주문이 없습니다"));
        return withItems(List.of(row)).get(0);
    }

    /** delivery(READY, SHIPPED, DELIVERED)와 주문일 기간(from, to 포함, KST)은 비우면 거르지 않는다 */
    public List<SellerLine> sellerLines(long memberId, int page, int size, String delivery, LocalDate from, LocalDate to) {
        if (delivery != null && !List.of("READY", "SHIPPED", "DELIVERED").contains(delivery)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "배송 상태가 올바르지 않습니다");
        }
        long sellerId = products.findSellerId(memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "판매자 정보가 없습니다"));
        int safeSize = clampSize(size);
        return orders.findSellerLines(sellerId, delivery,
                from == null ? null : from.atStartOfDay(KST).toOffsetDateTime(),
                to == null ? null : to.plusDays(1).atStartOfDay(KST).toOffsetDateTime(),
                safeSize, Math.max(page, 0) * safeSize);
    }

    // 주문마다 항목을 따로 조회하지 않고 한 번에 가져와 묶는다
    private List<OrderView> withItems(List<OrderRow> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, List<ItemView>> items = orders.findItemsByOrderIds(rows.stream().map(OrderRow::id).toList())
                .stream().collect(Collectors.groupingBy(ItemRow::orderId, Collectors.mapping(
                        i -> new ItemView(i.id(), i.productId(), i.productName(), i.unitPrice(), i.quantity(), i.amount(),
                                i.refunded(), i.deliveryStatus(), i.trackingNo(), i.reviewed(),
                                i.returnType(), i.returnStatus(), i.returnReply(), i.returnable(), i.refundedQuantity(), i.imageUrl(), i.returnQuantity()),
                        Collectors.toList())));
        return rows.stream().map(r -> new OrderView(r.id(), r.status(), r.totalAmount(), r.orderedAt(),
                r.recipient(), r.phone(), r.address(), items.getOrDefault(r.id(), List.of()),
                r.couponDiscount(), r.pointsUsed())).toList();
    }

    private static int clampSize(int size) {
        return Math.min(Math.max(size, 1), 100);
    }
}
