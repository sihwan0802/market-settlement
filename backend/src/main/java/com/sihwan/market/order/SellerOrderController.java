package com.sihwan.market.order;

import com.sihwan.market.order.OrderDtos.SellerLine;
import com.sihwan.market.order.OrderDtos.SellerRefundRequest;
import com.sihwan.market.order.OrderDtos.ShipRequest;
import com.sihwan.market.refund.RefundService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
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

    private final RefundService refunds;

    public SellerOrderController(OrderQueryService query, OrderService service, RefundService refunds) {
        this.refunds = refunds;
        this.query = query;
        this.service = service;
    }

    @PostMapping("/items/{itemId}/ship")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void ship(@AuthenticationPrincipal Jwt jwt, @PathVariable long itemId,
                     @Valid @RequestBody ShipRequest req) {
        service.ship(Long.parseLong(jwt.getSubject()), itemId, req.trackingNo());
    }

    @PostMapping("/items/{itemId}/refund")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void refund(@AuthenticationPrincipal Jwt jwt, @PathVariable long itemId,
                       @Valid @RequestBody SellerRefundRequest req) {
        refunds.refundBySeller(Long.parseLong(jwt.getSubject()), itemId, req.quantity(), req.reason().strip());
    }

    @GetMapping
    public List<SellerLine> list(@AuthenticationPrincipal Jwt jwt,
                                 @RequestParam(defaultValue = "0") int page,
                                 @RequestParam(defaultValue = "20") int size,
                                 @RequestParam(required = false) String delivery,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return query.sellerLines(Long.parseLong(jwt.getSubject()), page, size, delivery, from, to);
    }
}
