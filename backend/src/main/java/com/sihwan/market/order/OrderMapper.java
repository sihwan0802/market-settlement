package com.sihwan.market.order;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface OrderMapper {

    // 확인과 차감을 한 쿼리로 처리한다. 영향 행이 0이면 재고 부족
    @Update("UPDATE inventory SET stock = stock - #{qty}, updated_at = now() "
            + "WHERE product_id = #{productId} AND stock >= #{qty}")
    int decreaseStock(@Param("productId") long productId, @Param("qty") int qty);

    @Select("INSERT INTO orders (buyer_id, status, total_amount, recipient, phone, address, coupon_discount, points_used) "
            + "VALUES (#{buyerId}, 'CREATED', #{total}, #{recipient,jdbcType=VARCHAR}, #{phone,jdbcType=VARCHAR}, "
            + "#{address,jdbcType=VARCHAR}, #{couponDiscount}, #{pointsUsed}) RETURNING id")
    long insertOrder(@Param("buyerId") long buyerId, @Param("total") long total, @Param("recipient") String recipient,
                     @Param("phone") String phone, @Param("address") String address,
                     @Param("couponDiscount") long couponDiscount, @Param("pointsUsed") long pointsUsed);

    @Update("INSERT INTO order_item (order_id, product_id, seller_id, unit_price, quantity, amount, option_id, option_name, "
            + "coupon_share, point_share, product_name) "
            + "VALUES (#{orderId}, #{productId}, #{sellerId}, #{unitPrice}, #{qty}, #{amount}, "
            + "#{optionId,jdbcType=BIGINT}, #{optionName,jdbcType=VARCHAR}, #{couponShare}, #{pointShare}, #{productName})")
    void insertItem(@Param("orderId") long orderId, @Param("productId") long productId,
                    @Param("sellerId") long sellerId, @Param("unitPrice") long unitPrice,
                    @Param("qty") int qty, @Param("amount") long amount, @Param("optionId") Long optionId,
                    @Param("optionName") String optionName, @Param("couponShare") long couponShare,
                    @Param("pointShare") long pointShare, @Param("productName") String productName);

    @Select("SELECT id, buyer_id, status, total_amount FROM orders WHERE id = #{id}")
    Optional<Order> findById(@Param("id") long id);

    @Update("UPDATE orders SET status = 'PAID' WHERE id = #{id} AND status = 'CREATED'")
    int markPaid(@Param("id") long id);

    // 선착순 상품이 하나라도 들어 있는 주문은 flashMinutes, 나머지는 minutes가 지나면 만료
    @Select("SELECT o.id FROM orders o WHERE o.status = 'CREATED' AND o.ordered_at < now() - make_interval(mins => "
            + "CASE WHEN EXISTS (SELECT 1 FROM order_item oi JOIN product p ON p.id = oi.product_id "
            + "WHERE oi.order_id = o.id AND p.flash_sale) THEN #{flashMinutes} ELSE #{minutes} END)")
    List<Long> findExpiredIds(@Param("minutes") int minutes, @Param("flashMinutes") int flashMinutes);

    @Update("UPDATE orders SET status = 'CANCELED' WHERE id = #{id} AND status = 'CREATED'")
    int cancel(@Param("id") long id);

    @Update("UPDATE inventory SET stock = stock + oi.quantity, updated_at = now() "
            + "FROM order_item oi WHERE oi.order_id = #{orderId} AND oi.option_id IS NULL "
            + "AND inventory.product_id = oi.product_id")
    void restoreStock(@Param("orderId") long orderId);

    @Update("UPDATE product_option SET stock = product_option.stock + oi.quantity "
            + "FROM order_item oi WHERE oi.order_id = #{orderId} AND product_option.id = oi.option_id")
    void restoreOptionStock(@Param("orderId") long orderId);

    @Update("UPDATE product_option SET stock = stock + #{qty} WHERE id = #{optionId}")
    void increaseOptionStock(@Param("optionId") long optionId, @Param("qty") int qty);

    @Select("SELECT id, order_id, product_id, quantity, amount, delivery_status, option_id, coupon_share, point_share FROM order_item WHERE id = #{itemId} AND order_id = #{orderId}")
    Optional<OrderItem> findItem(@Param("orderId") long orderId, @Param("itemId") long itemId);

    @Select("SELECT id, order_id, product_id, quantity, amount, delivery_status, option_id, coupon_share, point_share FROM order_item WHERE order_id = #{orderId} ORDER BY id")
    List<OrderItem> findItemsOf(@Param("orderId") long orderId);

    @Select("SELECT product_id FROM order_item WHERE order_id = #{orderId}")
    List<Long> findProductIds(@Param("orderId") long orderId);


    @Select("SELECT id FROM orders WHERE id = #{id} FOR UPDATE")
    long lockById(@Param("id") long id);

    @Update("UPDATE orders SET status = #{status} WHERE id = #{id} AND status IN ('PAID', 'PARTIAL_REFUNDED')")
    int updateRefundStatus(@Param("id") long id, @Param("status") String status);

    @Update("UPDATE inventory SET stock = stock + #{qty}, updated_at = now() WHERE product_id = #{productId}")
    void increaseStock(@Param("productId") long productId, @Param("qty") int qty);

    @Select("<script>SELECT id, status, total_amount, ordered_at, recipient, phone, address, coupon_discount, points_used FROM orders WHERE buyer_id = #{buyerId} "
            + "AND status != 'CANCELED' <if test='beforeAt != null'>AND (ordered_at, id) &lt; (#{beforeAt}, #{beforeId}) </if>"
            + "ORDER BY ordered_at DESC, id DESC LIMIT #{limit}</script>")
    List<OrderDtos.OrderRow> findByBuyer(@Param("buyerId") long buyerId, @Param("limit") int limit,
                                         @Param("beforeAt") OffsetDateTime beforeAt, @Param("beforeId") Long beforeId);

    @Select("SELECT id, status, total_amount, ordered_at, recipient, phone, address, coupon_discount, points_used FROM orders WHERE id = #{id} AND buyer_id = #{buyerId}")
    Optional<OrderDtos.OrderRow> findOneByBuyer(@Param("id") long id, @Param("buyerId") long buyerId);

    @Select("<script>SELECT oi.id, oi.order_id, oi.product_id, oi.product_name || COALESCE(' (' || oi.option_name || ')', '') AS product_name, oi.unit_price, oi.quantity, oi.amount, "
            + "(SELECT COALESCE(sum(r.quantity), 0) FROM refund r WHERE r.order_item_id = oi.id AND r.status &lt;&gt; 'FAILED') &gt;= oi.quantity AS refunded, "
            + "oi.delivery_status, oi.tracking_no, "
            + "EXISTS (SELECT 1 FROM review v WHERE v.order_item_id = oi.id) AS reviewed, "
            + "rr.type AS return_type, rr.status AS return_status, rr.reply AS return_reply, "
            + "COALESCE(oi.delivery_status = 'SHIPPED' OR (oi.delivery_status = 'DELIVERED' "
            + "AND oi.delivered_at &gt; now() - interval '7 days'), FALSE) AS returnable, "
            + "(SELECT COALESCE(sum(r.quantity), 0) FROM refund r WHERE r.order_item_id = oi.id AND r.status &lt;&gt; 'FAILED')::int AS refunded_quantity, "
            + "(SELECT p.image_url FROM product p WHERE p.id = oi.product_id) AS image_url, rr.quantity AS return_quantity "
            + "FROM order_item oi "
            + "LEFT JOIN LATERAL (SELECT type, status, reply, quantity FROM return_request "
            + "  WHERE order_item_id = oi.id ORDER BY id DESC LIMIT 1) rr ON TRUE "
            + "WHERE oi.order_id IN <foreach collection='ids' item='i' open='(' separator=',' close=')'>#{i}</foreach> "
            + "ORDER BY oi.id</script>")
    List<OrderDtos.ItemRow> findItemsByOrderIds(@Param("ids") List<Long> ids);

    @Select("SELECT order_id FROM order_item WHERE id = #{itemId} AND seller_id = #{sellerId}")
    Optional<Long> findOrderIdOfSellerItem(@Param("itemId") long itemId, @Param("sellerId") long sellerId);

    // 결제됐고 배송지가 있으며 환불이 걸려 있지 않은 항목만 발송한다
    @Update("UPDATE order_item oi SET delivery_status = 'SHIPPED', tracking_no = #{trackingNo,jdbcType=VARCHAR}, shipped_at = now() "
            + "FROM orders o WHERE o.id = oi.order_id AND oi.id = #{itemId} AND oi.delivery_status = 'READY' "
            + "AND o.status IN ('PAID', 'PARTIAL_REFUNDED') AND o.recipient IS NOT NULL "
            + "AND (SELECT COALESCE(sum(r.quantity), 0) FROM refund r WHERE r.order_item_id = oi.id AND r.status <> 'FAILED') < oi.quantity "
            + "AND NOT EXISTS (SELECT 1 FROM refund r WHERE r.order_item_id = oi.id AND r.status = 'REQUESTED')")
    int ship(@Param("itemId") long itemId, @Param("trackingNo") String trackingNo);

    @Update("UPDATE order_item SET delivery_status = 'DELIVERED', delivered_at = now() "
            + "WHERE id = #{itemId} AND order_id = #{orderId} AND delivery_status = 'SHIPPED'")
    int receive(@Param("orderId") long orderId, @Param("itemId") long itemId);

    // 한 항목이라도 발송했으면 바꿀 수 없다
    @Update("UPDATE orders o SET recipient = #{to.recipient}, phone = #{to.phone}, address = #{to.address} "
            + "WHERE o.id = #{orderId} AND o.status IN ('CREATED', 'PAID', 'PARTIAL_REFUNDED') "
            + "AND NOT EXISTS (SELECT 1 FROM order_item oi WHERE oi.order_id = o.id AND oi.delivery_status <> 'READY')")
    int updateShipping(@Param("orderId") long orderId, @Param("to") OrderDtos.Shipping to);

    record Unconfirmed(long buyerId, long orderId, long itemId) {}

    // 반품·교환을 신청해 둔 상품과 전부 환불한 상품은 빼고
    @Select("SELECT o.buyer_id, oi.order_id, oi.id AS item_id FROM order_item oi JOIN orders o ON o.id = oi.order_id "
            + "WHERE oi.delivery_status = 'SHIPPED' AND oi.shipped_at < now() - interval '7 days' "
            + "AND NOT EXISTS (SELECT 1 FROM return_request rr WHERE rr.order_item_id = oi.id AND rr.status = 'REQUESTED') "
            + "AND (SELECT COALESCE(sum(r.quantity), 0) FROM refund r WHERE r.order_item_id = oi.id AND r.status = 'COMPLETED') < oi.quantity")
    List<Unconfirmed> findUnconfirmed();

    // 결제되지 않은 주문(CREATED, CANCELED)은 판매가 아니므로 뺀다. READY는 환불되지 않아 발송해야 하는 것만
    @Select("<script>SELECT o.id AS order_id, oi.id AS item_id, o.status, o.ordered_at, oi.product_id, oi.product_name || COALESCE(' (' || oi.option_name || ')', '') AS product_name, "
            + "oi.unit_price, oi.quantity, oi.amount, "
            + "(SELECT COALESCE(sum(r.quantity), 0) FROM refund r WHERE r.order_item_id = oi.id AND r.status &lt;&gt; 'FAILED') &gt;= oi.quantity AS refunded, "
            + "oi.delivery_status, oi.tracking_no, o.recipient, o.phone, o.address, "
            + "(SELECT COALESCE(sum(r.quantity), 0) FROM refund r WHERE r.order_item_id = oi.id AND r.status &lt;&gt; 'FAILED')::int AS refunded_quantity "
            + "FROM order_item oi JOIN orders o ON o.id = oi.order_id "
            + "WHERE oi.seller_id = #{sellerId} AND o.status IN ('PAID', 'PARTIAL_REFUNDED', 'REFUNDED') "
            + "<if test='delivery != null'>AND oi.delivery_status = #{delivery} </if>"
            + "<if test='delivery == &quot;READY&quot;'>AND (SELECT COALESCE(sum(r.quantity), 0) FROM refund r WHERE r.order_item_id = oi.id AND r.status &lt;&gt; 'FAILED') &lt; oi.quantity </if>"
            + "<if test='from != null'>AND o.ordered_at &gt;= #{from} </if>"
            + "<if test='to != null'>AND o.ordered_at &lt; #{to} </if>"
            + "ORDER BY oi.order_id DESC, oi.id DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<OrderDtos.SellerLine> findSellerLines(@Param("sellerId") long sellerId, @Param("delivery") String delivery,
                                               @Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to,
                                               @Param("limit") int limit, @Param("offset") int offset);
}
