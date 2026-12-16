package com.sihwan.market.product;

import com.sihwan.market.notification.NotificationMapper;
import com.sihwan.market.product.ProductDtos.CreateRequest;
import com.sihwan.market.product.ProductDtos.UpdateRequest;
import com.sihwan.market.seller.SellerMapper;
import java.util.List;
import java.util.Objects;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ProductService {

    private final ProductMapper products;
    private final ProductCache cache;

    private final StockReservation reservation;
    private final ProductOptionMapper options;
    private final SellerMapper sellers;
    private final NotificationMapper notifications;

    public ProductService(ProductMapper products, ProductCache cache, StockReservation reservation,
                          ProductOptionMapper options, SellerMapper sellers, NotificationMapper notifications) {
        this.notifications = notifications;
        this.sellers = sellers;
        this.options = options;
        this.reservation = reservation;
        this.products = products;
        this.cache = cache;
    }

    @Transactional
    public long create(long memberId, CreateRequest req) {
        long sellerId = sellerId(memberId);
        if (!sellers.isApproved(sellerId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "입점 승인 후에 상품을 등록할 수 있습니다");
        }
        long id = products.insertProduct(sellerId, req.name(), req.price(), req.flashSale(),
                req.description(), req.imageUrl(), req.category());
        products.insertInventory(id, req.stock());
        cache.evictAfterCommit(id);
        return id;
    }

    public Product get(long id) {
        return cache.getDetail(id).orElseGet(() -> {
            Product p = products.findById(id)
                    .filter(found -> !"HIDDEN".equals(found.status()))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "상품이 없습니다"));
            cache.putDetail(p);
            return p;
        });
    }

    public List<Product> list(String q, Long sellerId, String category, Long minPrice, Long maxPrice,
                              ProductSort sort, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        String pattern = null;
        if (q != null && !q.isBlank()) {
            // %와 _는 글자 그대로 찾는다
            String word = q.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
            pattern = "%" + word + "%";
        }
        // 조건 없는 첫 화면 목록만 캐시한다. 조건 조합은 종류가 많다
        boolean plain = pattern == null && sellerId == null && category == null && minPrice == null
                && maxPrice == null && sort == ProductSort.LATEST;
        if (plain) {
            var cached = cache.getList(safePage, safeSize);
            if (cached.isPresent()) {
                return cached.get();
            }
        }
        List<Product> list = products.findList(pattern, sellerId, category, minPrice, maxPrice, sort,
                safeSize, safePage * safeSize, false);
        if (plain) {
            cache.putList(safePage, safeSize, list);
        }
        return list;
    }

    /** 판매자 본인의 상품. 재고를 바로 고쳐야 해서 캐시를 거치지 않는다. */
    public List<Product> mine(long memberId, String category, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return products.findList(null, sellerId(memberId), category, null, null, ProductSort.LATEST,
                safeSize, Math.max(page, 0) * safeSize, true);
    }

    @Transactional
    public void update(long memberId, long id, UpdateRequest req) {
        owned(memberId, id);
        products.updateProduct(id, req.name(), req.price(), req.status(), req.description(), req.imageUrl(),
                req.category());
        if (options.findActive(id).isEmpty()) {
            products.updateStock(id, req.stock()); // 옵션 상품의 stock은 옵션 합계라 덮어쓰지 않는다
        }
        cache.evictAfterCommit(id);
        reservation.invalidateAfterCommit(id);
    }

    // 주문 항목이 상품을 참조하므로 행을 지우지 않고 숨긴다
    @Transactional
    public void delete(long memberId, long id) {
        owned(memberId, id);
        products.delete(id);
        cache.evictAfterCommit(id);
    }

    /** 판매자가 탈퇴하거나 정지될 때 가게의 상품을 모두 숨긴다. 판매자가 아닌 회원이면 아무것도 하지 않는다. */
    @Transactional
    public void hideAllOfSeller(long memberId) {
        products.findSellerId(memberId).ifPresent(sellerId -> {
            for (long id : products.hideAllOfSeller(sellerId)) {
                cache.evictAfterCommit(id);
                reservation.invalidateAfterCommit(id);
            }
        });
    }

    public List<ProductMapper.AdminRow> listForAdmin(String q, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        String pattern = q == null || q.isBlank() ? null
                : "%" + q.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return products.findForAdmin(pattern, safeSize, Math.max(page, 0) * safeSize);
    }

    /** 관리자가 상품을 숨긴다. 판매자에게 알리고, 선착순 재고 선점과 캐시도 비운다. */
    @Transactional
    public boolean block(long id, String reason) {
        if (products.block(id, reason) == 0) {
            return false;
        }
        notifications.toSellerOfProduct(id, "상품이 관리자에 의해 숨겨졌습니다: " + reason, "seller-products");
        cache.evictAfterCommit(id);
        reservation.invalidateAfterCommit(id);
        return true;
    }

    @Transactional
    public void unblock(long id) {
        if (products.unblock(id) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "관리자가 숨긴 상품이 아닙니다");
        }
        notifications.toSellerOfProduct(id, "관리자의 상품 숨김이 해제되었습니다", "seller-products");
        cache.evictAfterCommit(id);
        reservation.invalidateAfterCommit(id);
    }

    @Transactional
    public void setOptions(long memberId, long productId, List<ProductOptionController.Option> next) {
        if (owned(memberId, productId).flashSale()) {
            // 선착순 재고 선점은 상품 단위라 옵션을 지원하지 않는다
            throw new ResponseStatusException(HttpStatus.CONFLICT, "선착순 상품에는 옵션을 둘 수 없습니다");
        }
        var kept = next.stream().map(ProductOptionController.Option::id).filter(Objects::nonNull).toList();
        try {
            options.findActive(productId).stream().filter(o -> !kept.contains(o.id()))
                    .forEach(o -> options.deactivate(o.id(), productId));
            for (var o : next) {
                if (o.id() == null) {
                    options.insert(productId, o.name().strip(), o.extraPrice(), o.stock());
                } else if (options.update(o.id(), productId, o.name().strip(), o.extraPrice(), o.stock()) == 0) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "옵션이 없습니다");
                }
            }
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "옵션 이름이 겹칩니다");
        }
        cache.evictAfterCommit(productId);
    }

    private long sellerId(long memberId) {
        return products.findSellerId(memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "판매자 정보가 없습니다"));
    }

    private Product owned(long memberId, long id) {
        Product p = products.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "상품이 없습니다"));
        if (p.sellerId() != sellerId(memberId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "다른 판매자의 상품입니다");
        }
        return p;
    }
}
