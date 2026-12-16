package com.sihwan.market.refund;

import com.sihwan.market.order.OrderQueryService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReturnController {

    private static final String BUYER_PATH = "/api/orders/{orderId}/items/{itemId}/return";

    private final ReturnService service;
    private final ReturnMapper returns;
    private final OrderQueryService orders;

    public ReturnController(ReturnService service, ReturnMapper returns, OrderQueryService orders) {
        this.service = service;
        this.returns = returns;
        this.orders = orders;
    }

    @PostMapping(BUYER_PATH)
    @ResponseStatus(HttpStatus.CREATED)
    public void request(@AuthenticationPrincipal Jwt jwt, @PathVariable long orderId, @PathVariable long itemId,
                        @Valid @RequestBody ReturnDtos.Request req) {
        orders.myOrder(id(jwt), orderId); // 내 주문이 아니면 404
        service.request(orderId, itemId, req);
    }

    @DeleteMapping(BUYER_PATH)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable long orderId, @PathVariable long itemId) {
        orders.myOrder(id(jwt), orderId);
        service.cancel(orderId, itemId);
    }

    @GetMapping("/api/seller/returns")
    public List<ReturnDtos.SellerReturn> list(@AuthenticationPrincipal Jwt jwt,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return returns.findBySeller(id(jwt), safeSize, Math.max(page, 0) * safeSize);
    }

    @PostMapping("/api/seller/returns/{returnId}/complete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void complete(@AuthenticationPrincipal Jwt jwt, @PathVariable long returnId,
                         @Valid @RequestBody ReturnDtos.CompleteRequest req) {
        service.complete(id(jwt), returnId, req.trackingNo());
    }

    @PostMapping("/api/seller/returns/{returnId}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reject(@AuthenticationPrincipal Jwt jwt, @PathVariable long returnId,
                       @Valid @RequestBody ReturnDtos.RejectRequest req) {
        service.reject(id(jwt), returnId, req.reply());
    }

    @GetMapping("/api/admin/returns")
    public List<ReturnDtos.SellerReturn> suspendedList(@RequestParam(defaultValue = "0") int page,
                                                       @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return returns.findOfSuspendedSellers(safeSize, Math.max(page, 0) * safeSize);
    }

    @PostMapping("/api/admin/returns/{returnId}/refund")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void refundByAdmin(@PathVariable long returnId) {
        service.refundByAdmin(returnId);
    }

    @PostMapping("/api/admin/returns/{returnId}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void rejectByAdmin(@PathVariable long returnId, @Valid @RequestBody ReturnDtos.RejectRequest req) {
        service.rejectByAdmin(returnId, req.reply());
    }

    private static long id(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
