package com.sihwan.market.review;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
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
import org.springframework.web.server.ResponseStatusException;

@RestController
public class ReviewController {

    public record WriteRequest(@Min(1) @Max(5) int rating, @NotBlank @Size(max = 1000) String content) {}

    public record Page(double average, long count, List<ReviewMapper.Review> reviews) {}

    private static final String ITEM = "/api/orders/{orderId}/items/{itemId}/review";

    private final ReviewMapper reviews;

    public ReviewController(ReviewMapper reviews) {
        this.reviews = reviews;
    }

    @GetMapping("/api/products/{productId}/reviews")
    public Page list(@PathVariable long productId, @RequestParam(defaultValue = "0") int page,
                     @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        var summary = reviews.summary(productId);
        return new Page(summary.average(), summary.count(),
                reviews.findByProduct(productId, safeSize, Math.max(page, 0) * safeSize));
    }

    @PostMapping(ITEM)
    @ResponseStatus(HttpStatus.CREATED)
    public void write(@AuthenticationPrincipal Jwt jwt, @PathVariable long orderId, @PathVariable long itemId,
                      @Valid @RequestBody WriteRequest req) {
        long memberId = Long.parseLong(jwt.getSubject());
        try {
            if (reviews.insert(memberId, orderId, itemId, req.rating(), req.content().strip()) > 0) {
                return;
            }
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 리뷰를 작성했습니다");
        }
        if (!reviews.owns(memberId, orderId, itemId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "주문 항목이 없습니다");
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "수령확인한 상품만 리뷰를 쓸 수 있습니다");
    }

    @DeleteMapping(ITEM)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable long orderId, @PathVariable long itemId) {
        if (reviews.delete(Long.parseLong(jwt.getSubject()), orderId, itemId) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "리뷰가 없습니다");
        }
    }
}
