package com.sihwan.market.review;

import com.sihwan.market.product.ImageController;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class ReviewController {

    public record WriteRequest(@Min(1) @Max(5) int rating, @NotBlank @Size(max = 1000) String content) {}

    public record Page(double average, long count, List<ReviewMapper.Review> reviews) {}

    private static final int MAX_PHOTOS = 5;
    private static final int MAX_PHOTO_BYTES = 2 * 1024 * 1024;
    private static final String ITEM = "/api/orders/{orderId}/items/{itemId}/review";

    private final ReviewMapper reviews;

    public ReviewController(ReviewMapper reviews) {
        this.reviews = reviews;
    }

    @GetMapping("/api/products/{productId}/reviews")
    public Page list(@PathVariable long productId, @RequestParam(defaultValue = "LATEST") ReviewSort sort,
                     @RequestParam(defaultValue = "false") boolean photoOnly,
                     @RequestParam(defaultValue = "0") int page,
                     @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        var summary = reviews.summary(productId);
        return new Page(summary.average(), summary.count(),
                reviews.findByProduct(productId, sort, photoOnly, safeSize, Math.max(page, 0) * safeSize));
    }

    @PostMapping(value = ITEM, consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public void write(@AuthenticationPrincipal Jwt jwt, @PathVariable long orderId, @PathVariable long itemId,
                      @Valid @RequestBody WriteRequest req) {
        create(Long.parseLong(jwt.getSubject()), orderId, itemId, req);
    }

    /** 사진이 있는 리뷰. 사진 하나라도 잘못되면 리뷰도 저장하지 않는다. */
    @PostMapping(value = ITEM, consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public void writeWithPhotos(@AuthenticationPrincipal Jwt jwt, @PathVariable long orderId, @PathVariable long itemId,
                                @Valid @ModelAttribute WriteRequest req,
                                @RequestParam(name = "photos", required = false) List<MultipartFile> files)
            throws IOException {
        List<MultipartFile> photos = files == null ? List.of() : files;
        if (photos.size() > MAX_PHOTOS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "사진은 " + MAX_PHOTOS + "장까지 올릴 수 있습니다");
        }
        long reviewId = create(Long.parseLong(jwt.getSubject()), orderId, itemId, req);
        for (MultipartFile photo : photos) {
            if (photo.getSize() > MAX_PHOTO_BYTES) {
                throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "사진은 2MB까지 올릴 수 있습니다");
            }
            byte[] data = photo.getBytes();
            reviews.insertPhoto(reviewId, ImageController.sniff(data), data);
        }
    }

    @GetMapping("/api/review-images/{id}")
    public ResponseEntity<byte[]> photo(@PathVariable long id) {
        var photo = reviews.findPhoto(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "사진이 없습니다"));
        // 리뷰를 지우면 사진도 없어져야 해서 캐시는 하루만 둔다
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(photo.contentType()))
                .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePublic()).body(photo.data());
    }

    private long create(long memberId, long orderId, long itemId, WriteRequest req) {
        try {
            Long id = reviews.insert(memberId, orderId, itemId, req.rating(), req.content().strip());
            if (id != null) {
                return id;
            }
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 리뷰를 작성했습니다");
        }
        if (!reviews.owns(memberId, orderId, itemId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "주문 항목이 없습니다");
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "수령확인하고 전부 환불하지 않은 상품만 리뷰를 쓸 수 있습니다");
    }

    @DeleteMapping(ITEM)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable long orderId, @PathVariable long itemId) {
        if (reviews.delete(Long.parseLong(jwt.getSubject()), orderId, itemId) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "리뷰가 없습니다");
        }
    }
}
