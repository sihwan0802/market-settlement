package com.sihwan.market.product;

import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/seller/products")
public class SellerProductController {

    private final ProductService service;

    public SellerProductController(ProductService service) {
        this.service = service;
    }

    @GetMapping
    public List<Product> mine(@AuthenticationPrincipal Jwt jwt,
                              @RequestParam(required = false) String category,
                              @RequestParam(defaultValue = "0") int page,
                              @RequestParam(defaultValue = "20") int size) {
        return service.mine(Long.parseLong(jwt.getSubject()), category, page, size);
    }
}
