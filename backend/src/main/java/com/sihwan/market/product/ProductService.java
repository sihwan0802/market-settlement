package com.sihwan.market.product;

import com.sihwan.market.product.ProductDtos.CreateRequest;
import com.sihwan.market.product.ProductDtos.UpdateRequest;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ProductService {

    private final ProductMapper products;
    private final ProductCache cache;

    private final StockReservation reservation;

    public ProductService(ProductMapper products, ProductCache cache, StockReservation reservation) {
        this.reservation = reservation;
        this.products = products;
        this.cache = cache;
    }

    @Transactional
    public long create(long memberId, CreateRequest req) {
        long sellerId = sellerId(memberId);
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
                safeSize, safePage * safeSize);
        if (plain) {
            cache.putList(safePage, safeSize, list);
        }
        return list;
    }

    /** 판매자 본인의 상품. 재고를 바로 고쳐야 해서 캐시를 거치지 않는다. */
    public List<Product> mine(long memberId, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return products.findList(null, sellerId(memberId), null, null, null, ProductSort.LATEST,
                safeSize, Math.max(page, 0) * safeSize);
    }

    @Transactional
    public void update(long memberId, long id, UpdateRequest req) {
        owned(memberId, id);
        products.updateProduct(id, req.name(), req.price(), req.status(), req.description(), req.imageUrl(),
                req.category());
        products.updateStock(id, req.stock());
        cache.evictAfterCommit(id);
        reservation.invalidateAfterCommit(id);
    }

    // 주문 항목이 상품을 참조하므로 행을 지우지 않고 숨긴다
    @Transactional
    public void delete(long memberId, long id) {
        owned(memberId, id);
        products.hide(id);
        cache.evictAfterCommit(id);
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
