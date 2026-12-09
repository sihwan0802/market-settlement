package com.sihwan.market.product;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 관리자의 상품 조회와 숨기기. */
@RestController
public class AdminProductController {

    public record BlockRequest(@NotBlank @Size(max = 200) String reason) {}

    private final ProductService service;

    public AdminProductController(ProductService service) {
        this.service = service;
    }

    @GetMapping("/api/admin/products")
    public List<ProductMapper.AdminRow> list(@RequestParam(required = false) String q,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "20") int size) {
        return service.listForAdmin(q, page, size);
    }

    @PostMapping("/api/admin/products/{id}/block")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void block(@PathVariable long id, @Valid @RequestBody BlockRequest req) {
        if (!service.block(id, req.reason().strip())) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.CONFLICT, "없거나 이미 숨겨진 상품입니다");
        }
    }

    @PostMapping("/api/admin/products/{id}/unblock")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unblock(@PathVariable long id) {
        service.unblock(id);
    }
}
