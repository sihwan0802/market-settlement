package com.sihwan.market.order;

import com.sihwan.market.order.OrderDtos.CreateRequest;
import com.sihwan.market.order.OrderDtos.CreatedResponse;
import com.sihwan.market.order.OrderDtos.OrderView;
import jakarta.validation.Valid;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService service;
    private final OrderQueryService query;

    private final OrderExpiryService expiry;

    public OrderController(OrderService service, OrderQueryService query, OrderExpiryService expiry) {
        this.expiry = expiry;
        this.query = query;
        this.service = service;
    }

    @PostMapping("/quote")
    public OrderDtos.Quote quote(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody OrderDtos.QuoteRequest req) {
        return service.quote(Long.parseLong(jwt.getSubject()), req);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreatedResponse create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateRequest req) {
        return service.create(Long.parseLong(jwt.getSubject()), req);
    }

    @GetMapping
    public List<OrderView> list(@AuthenticationPrincipal Jwt jwt,
                                @RequestParam(defaultValue = "20") int size,
                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime beforeAt,
                                @RequestParam(required = false) Long beforeId) {
        return query.myOrders(Long.parseLong(jwt.getSubject()), size, beforeAt, beforeId);
    }

    @PostMapping("/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        query.myOrder(Long.parseLong(jwt.getSubject()), id); // 내 주문이 아니면 404
        if (!expiry.cancel(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "결제대기 주문만 취소할 수 있습니다");
        }
    }

    @PutMapping("/{id}/shipping")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeShipping(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                               @Valid @RequestBody OrderDtos.Shipping req) {
        query.myOrder(Long.parseLong(jwt.getSubject()), id); // 내 주문이 아니면 404
        service.changeShipping(id, req);
    }

    @PostMapping("/{id}/items/{itemId}/receive")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void receive(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @PathVariable long itemId) {
        long buyerId = Long.parseLong(jwt.getSubject());
        query.myOrder(buyerId, id); // 내 주문이 아니면 404
        service.receive(buyerId, id, itemId);
    }

    @GetMapping("/{id}")
    public OrderView get(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return query.myOrder(Long.parseLong(jwt.getSubject()), id);
    }
}
