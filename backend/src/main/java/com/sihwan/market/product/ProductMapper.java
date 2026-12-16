package com.sihwan.market.product;

import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ProductMapper {

    String COLUMNS = "p.id, p.seller_id, p.name, p.price, p.status, p.flash_sale, "
            // 옵션이 있으면 옵션 재고의 합, 없으면 상품 재고
            + "COALESCE((SELECT sum(po.stock) FROM product_option po WHERE po.product_id = p.id AND po.active), i.stock)::int AS stock, "
            + "p.description, p.image_url, s.store_name, p.category, "
            // 볼 때마다 집계한다. 상품과 리뷰가 많아지면 상품에 평점·건수·판매량을 저장
            + "(SELECT COALESCE(round(avg(rv.rating), 1), 0)::float8 FROM review rv WHERE rv.product_id = p.id) AS rating, "
            + "(SELECT count(*) FROM review rv WHERE rv.product_id = p.id) AS review_count";
    // 인기는 결제된 수량. 취소한 주문과 환불한 항목은 뺀다
    String SOLD = "(SELECT COALESCE(sum(oi.quantity - (SELECT COALESCE(sum(rf.quantity), 0) FROM refund rf "
            + "WHERE rf.order_item_id = oi.id AND rf.status = 'COMPLETED')), 0) FROM order_item oi JOIN orders o ON o.id = oi.order_id "
            + "WHERE oi.product_id = p.id AND o.status IN ('PAID', 'PARTIAL_REFUNDED'))";
    String FROM = " FROM product p JOIN inventory i ON i.product_id = p.id JOIN seller s ON s.id = p.seller_id ";

    @Select("SELECT id FROM seller WHERE member_id = #{memberId}")
    Optional<Long> findSellerId(@Param("memberId") long memberId);

    @Select("INSERT INTO product (seller_id, name, price, flash_sale, description, image_url, category) "
            + "VALUES (#{sellerId}, #{name}, #{price}, #{flashSale}, "
            + "COALESCE(#{description,jdbcType=VARCHAR}, ''), COALESCE(#{imageUrl,jdbcType=VARCHAR}, ''), "
            + "COALESCE(#{category,jdbcType=VARCHAR}, 'ETC')) RETURNING id")
    long insertProduct(@Param("sellerId") long sellerId, @Param("name") String name,
                       @Param("price") long price, @Param("flashSale") boolean flashSale,
                       @Param("description") String description, @Param("imageUrl") String imageUrl,
                       @Param("category") String category);

    @Update("INSERT INTO inventory (product_id, stock) VALUES (#{productId}, #{stock})")
    void insertInventory(@Param("productId") long productId, @Param("stock") int stock);

    @Select("SELECT " + COLUMNS + FROM + "WHERE p.id = #{id}")
    Optional<Product> findById(@Param("id") long id);

    // 검색은 앞뒤 와일드카드라 인덱스를 못 탄다. 상품이 많아지면 pg_trgm 인덱스
    @Select("<script>SELECT " + COLUMNS + FROM
            // 판매자 본인 목록에는 숨긴 상품도 나와야 다시 열 수 있다
            + "WHERE <choose><when test='mine'>NOT p.deleted AND NOT p.blocked</when><otherwise>p.status != 'HIDDEN'</otherwise></choose> "
            + "<if test='pattern != null'>AND p.name ILIKE #{pattern} </if>"
            + "<if test='sellerId != null'>AND p.seller_id = #{sellerId} </if>"
            + "<if test='category != null'>AND p.category = #{category} </if>"
            + "<if test='minPrice != null'>AND p.price &gt;= #{minPrice} </if>"
            + "<if test='maxPrice != null'>AND p.price &lt;= #{maxPrice} </if>"
            + "ORDER BY <choose>"
            + "<when test='sort.name() == \"POPULAR\"'>" + SOLD + " DESC, </when>"
            + "<when test='sort.name() == \"RATING\"'>rating DESC, review_count DESC, </when>"
            + "<when test='sort.name() == \"REVIEWS\"'>review_count DESC, </when>"
            + "<when test='sort.name() == \"PRICE_ASC\"'>p.price, </when>"
            + "<when test='sort.name() == \"PRICE_DESC\"'>p.price DESC, </when>"
            + "</choose> p.id DESC LIMIT #{size} OFFSET #{offset}</script>")
    List<Product> findList(@Param("pattern") String pattern, @Param("sellerId") Long sellerId,
                           @Param("category") String category, @Param("minPrice") Long minPrice,
                           @Param("maxPrice") Long maxPrice, @Param("sort") ProductSort sort,
                           @Param("size") int size, @Param("offset") int offset, @Param("mine") boolean mine);

    // 관리자가 숨긴 상품은 판매자가 상태를 바꿔도 그대로다
    @Update("UPDATE product SET name = #{name}, price = #{price}, status = CASE WHEN blocked OR deleted THEN status ELSE #{status} END, "
            + "description = COALESCE(#{description,jdbcType=VARCHAR}, description), "
            + "image_url = COALESCE(#{imageUrl,jdbcType=VARCHAR}, image_url), "
            + "category = COALESCE(#{category,jdbcType=VARCHAR}, category) WHERE id = #{id}")
    void updateProduct(@Param("id") long id, @Param("name") String name,
                       @Param("price") long price, @Param("status") String status,
                       @Param("description") String description, @Param("imageUrl") String imageUrl,
                       @Param("category") String category);

    @Update("UPDATE inventory SET stock = #{stock}, updated_at = now() WHERE product_id = #{productId}")
    void updateStock(@Param("productId") long productId, @Param("stock") int stock);

    @Update("UPDATE product SET status = 'HIDDEN', deleted = TRUE WHERE id = #{id}")
    void delete(@Param("id") long id);

    @Select("UPDATE product SET status = 'HIDDEN' WHERE seller_id = #{sellerId} AND status <> 'HIDDEN' RETURNING id")
    List<Long> hideAllOfSeller(@Param("sellerId") long sellerId);

    record AdminRow(long id, String name, String storeName, String status, boolean blocked, String blockReason,
                    java.time.OffsetDateTime createdAt) {}

    // 숨겨진 상품까지 모두 본다
    @Select("<script>SELECT p.id, p.name, s.store_name, p.status, p.blocked, p.block_reason, p.created_at "
            + "FROM product p JOIN seller s ON s.id = p.seller_id "
            + "<if test='pattern != null'>WHERE p.name ILIKE #{pattern} </if>ORDER BY p.id DESC LIMIT #{size} OFFSET #{offset}</script>")
    List<AdminRow> findForAdmin(@Param("pattern") String pattern, @Param("size") int size, @Param("offset") int offset);

    @Update("UPDATE product SET blocked = TRUE, block_reason = #{reason}, status_before_block = status, status = 'HIDDEN' "
            + "WHERE id = #{id} AND NOT blocked")
    int block(@Param("id") long id, @Param("reason") String reason);

    // 숨기기 전 상태로 되돌린다(기록이 없으면 품절). 판매자가 정지·탈퇴 상태면 숨긴 채로 둔다
    @Update("UPDATE product p SET blocked = FALSE, block_reason = NULL, status = CASE WHEN EXISTS "
            + "(SELECT 1 FROM seller s JOIN member m ON m.id = s.member_id WHERE s.id = p.seller_id "
            + "AND (m.suspended_at IS NOT NULL OR m.withdrawn_at IS NOT NULL)) THEN 'HIDDEN' "
            + "ELSE COALESCE(p.status_before_block, 'SOLD_OUT') END WHERE p.id = #{id} AND p.blocked")
    int unblock(@Param("id") long id);
}
