package com.sihwan.market.order;

import com.sihwan.market.order.OrderDtos.SellerLine;
import com.sihwan.market.order.OrderDtos.ShipRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/seller/orders")
public class SellerOrderController {

    private final OrderQueryService query;

    private final OrderService service;

    public SellerOrderController(OrderQueryService query, OrderService service) {
        this.query = query;
        this.service = service;
    }

    @PostMapping("/items/{itemId}/ship")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void ship(@AuthenticationPrincipal Jwt jwt, @PathVariable long itemId,
                     @Valid @RequestBody ShipRequest req) {
        service.ship(Long.parseLong(jwt.getSubject()), itemId, req.trackingNo());
    }

    @GetMapping
    public List<SellerLine> list(@AuthenticationPrincipal Jwt jwt,
                                 @RequestParam(defaultValue = "0") int page,
                                 @RequestParam(defaultValue = "20") int size) {
        return query.sellerLines(Long.parseLong(jwt.getSubject()), page, size);
    }
}
