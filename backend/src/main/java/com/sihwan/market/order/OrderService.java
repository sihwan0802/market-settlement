package com.sihwan.market.order;

import com.sihwan.market.order.OrderDtos.CreateRequest;
import com.sihwan.market.order.OrderDtos.CreatedResponse;
import com.sihwan.market.order.OrderDtos.Item;
import com.sihwan.market.order.OrderDtos.Quote;
import com.sihwan.market.order.OrderDtos.StoreQuote;
import com.sihwan.market.order.OrderDtos.Shipping;
import com.sihwan.market.product.Product;
import com.sihwan.market.product.ProductMapper;
import com.sihwan.market.product.StockReservation;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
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

    public OrderService(OrderMapper orders, ProductMapper products, StockReservation reservation,
                        TransactionTemplate tx, ShippingMapper shipping) {
        this.shipping = shipping;
        this.orders = orders;
        this.products = products;
        this.reservation = reservation;
        this.tx = tx;
    }

    public void receive(long orderId, long itemId) {
        if (orders.receive(orderId, itemId) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "발송된 상품만 수령확인할 수 있습니다");
        }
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
        });
    }

    public Quote quote(List<Item> items) {
        Map<Long, Long> subtotals = new TreeMap<>();
        for (Item item : items) {
            Product p = onSale(item.productId());
            subtotals.merge(p.sellerId(), p.price() * item.quantity(), Long::sum);
        }
        List<StoreQuote> stores = subtotals.entrySet().stream().map(e -> {
            var policy = shipping.findPolicy(e.getKey());
            return new StoreQuote(policy.storeName(), e.getValue(), policy.feeFor(e.getValue()), policy.freeShippingOver());
        }).toList();
        long goods = stores.stream().mapToLong(StoreQuote::subtotal).sum();
        long fees = stores.stream().mapToLong(StoreQuote::shippingFee).sum();
        return new Quote(goods, fees, goods + fees, stores);
    }

    private Product onSale(long productId) {
        return products.findById(productId)
                .filter(x -> "ON_SALE".equals(x.status()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "구매할 수 없는 상품입니다"));
    }

    public CreatedResponse create(long buyerId, CreateRequest req) {
        // 선착순이 끝난 상품은 DB 연결을 잡기 전에 거절한다
        for (Item item : req.items()) {
            if (reservation.isSoldOut(item.productId(), item.quantity())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "재고가 부족합니다");
            }
        }
        return tx.execute(s -> createInTx(buyerId, req));
    }

    private CreatedResponse createInTx(long buyerId, CreateRequest req) {
        // 상품 id 순으로 잠그면 서로 다른 순서로 주문해도 데드락이 나지 않는다
        List<Item> items = req.items().stream().sorted(Comparator.comparingLong(Item::productId)).toList();
        for (int i = 1; i < items.size(); i++) {
            if (items.get(i).productId() == items.get(i - 1).productId()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "같은 상품이 중복되었습니다");
            }
        }

        long total = 0;
        Map<Long, Long> subtotals = new TreeMap<>();
        for (Item item : items) {
            Product p = onSale(item.productId());
            if (reservation.reserve(p, item.quantity()) == StockReservation.Result.SOLD_OUT) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "재고가 부족합니다");
            }
            if (orders.decreaseStock(p.id(), item.quantity()) == 0) {
                // 예외로 트랜잭션 전체가 롤백되어 앞에서 차감한 재고도 복구된다
                throw new ResponseStatusException(HttpStatus.CONFLICT, "재고가 부족합니다");
            }
            total += p.price() * item.quantity();
            subtotals.merge(p.sellerId(), p.price() * item.quantity(), Long::sum);
        }
        Map<Long, Long> fees = new TreeMap<>();
        subtotals.forEach((sellerId, subtotal) -> {
            long fee = shipping.findPolicy(sellerId).feeFor(subtotal);
            if (fee > 0) {
                fees.put(sellerId, fee);
            }
        });
        total += fees.values().stream().mapToLong(Long::longValue).sum();

        Shipping to = req.shipping();
        long orderId = orders.insertOrder(buyerId, total, to == null ? null : to.recipient(),
                to == null ? null : to.phone(), to == null ? null : to.address());
        for (Item item : items) {
            Product p = products.findById(item.productId()).orElseThrow();
            orders.insertItem(orderId, p.id(), p.sellerId(), p.price(), item.quantity(), p.price() * item.quantity());
        }
        fees.forEach((sellerId, fee) -> shipping.insertOrderShipping(orderId, sellerId, fee));
        return new CreatedResponse(orderId, total);
    }
}
