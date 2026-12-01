package com.sihwan.market.product;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/products/{productId}/options")
public class ProductOptionController {

    /** id가 있으면 기존 옵션 수정, 없으면 새 옵션. */
    public record Option(Long id, @NotBlank @Size(max = 50) String name,
                         @Min(0) @Max(100_000_000) long extraPrice, @Min(0) int stock) {}

    /** 보낸 목록이 전체다. 목록에 없는 옵션은 판매를 멈춘다. */
    public record Request(@NotNull @Size(max = 30) List<@Valid Option> options) {}

    private final ProductService service;
    private final ProductOptionMapper options;

    public ProductOptionController(ProductService service, ProductOptionMapper options) {
        this.service = service;
        this.options = options;
    }

    @GetMapping
    public List<ProductOption> list(@PathVariable long productId) {
        return options.findActive(productId);
    }

    @PutMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void replace(@AuthenticationPrincipal Jwt jwt, @PathVariable long productId, @Valid @RequestBody Request req) {
        service.setOptions(Long.parseLong(jwt.getSubject()), productId, req.options());
    }
}
