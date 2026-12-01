package com.sihwan.market.member;

import com.sihwan.market.order.OrderDtos.Shipping;
import com.sihwan.market.product.Product;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/me")
public class BuyerListController {

    public record Wished(boolean wished) {}

    private final BuyerListMapper lists;

    public BuyerListController(BuyerListMapper lists) {
        this.lists = lists;
    }

    @GetMapping("/addresses")
    public List<BuyerListMapper.SavedAddress> addresses(@AuthenticationPrincipal Jwt jwt) {
        return lists.findAddresses(memberId(jwt));
    }

    /** 같은 배송지를 다시 저장하면 그대로 둔다. */
    @PostMapping("/addresses")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void saveAddress(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Shipping address) {
        long memberId = memberId(jwt);
        if (lists.insertAddress(memberId, address) == 0 && !lists.hasAddress(memberId, address)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "배송지는 10개까지 저장할 수 있습니다");
        }
    }

    @DeleteMapping("/addresses/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAddress(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        if (lists.deleteAddress(memberId(jwt), id) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "배송지가 없습니다");
        }
    }

    @GetMapping("/wishes")
    public List<Product> wishes(@AuthenticationPrincipal Jwt jwt,
                                @RequestParam(defaultValue = "0") int page,
                                @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return lists.findWishes(memberId(jwt), safeSize, Math.max(page, 0) * safeSize);
    }

    @GetMapping("/wishes/{productId}")
    public Wished wished(@AuthenticationPrincipal Jwt jwt, @PathVariable long productId) {
        return new Wished(lists.hasWish(memberId(jwt), productId));
    }

    @PutMapping("/wishes/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void wish(@AuthenticationPrincipal Jwt jwt, @PathVariable long productId) {
        if (!lists.productVisible(productId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "상품이 없습니다");
        }
        lists.insertWish(memberId(jwt), productId);
    }

    @DeleteMapping("/wishes/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unwish(@AuthenticationPrincipal Jwt jwt, @PathVariable long productId) {
        lists.deleteWish(memberId(jwt), productId);
    }

    private static long memberId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
