package com.sihwan.market.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class ShippingController {

    public record PolicyRequest(@Min(0) @Max(100_000) long shippingFee, @Min(0) @Max(10_000_000) long freeShippingOver) {}

    private final ShippingMapper shipping;

    public ShippingController(ShippingMapper shipping) {
        this.shipping = shipping;
    }

    @GetMapping("/api/products/{productId}/shipping")
    public ShippingMapper.Policy ofProduct(@PathVariable long productId) {
        return shipping.findPolicyByProduct(productId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "상품이 없습니다"));
    }

    @GetMapping("/api/seller/shipping-policy")
    public ShippingMapper.Policy mine(@AuthenticationPrincipal Jwt jwt) {
        return shipping.findPolicyByMember(Long.parseLong(jwt.getSubject()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "판매자 정보가 없습니다"));
    }

    @PutMapping("/api/seller/shipping-policy")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PolicyRequest req) {
        if (shipping.updatePolicy(Long.parseLong(jwt.getSubject()), req.shippingFee(), req.freeShippingOver()) == 0) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "판매자 정보가 없습니다");
        }
    }
}
