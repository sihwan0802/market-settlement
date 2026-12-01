package com.sihwan.market.order;

import java.time.OffsetDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 관리자용 조회. 배송지는 필요하지 않아 가져오지 않는다. */
@Mapper
public interface AdminOrderMapper {

    record Row(long id, String status, long totalAmount, OffsetDateTime orderedAt, String buyerEmail) {}

    record Refund(long id, long orderId, String productName, long amount, String reason, String status,
                  OffsetDateTime requestedAt, OffsetDateTime refundedAt) {}

    @Select("<script>SELECT o.id, o.status, o.total_amount, o.ordered_at, m.email AS buyer_email "
            + "FROM orders o JOIN member m ON m.id = o.buyer_id "
            + "<if test='orderId != null'>WHERE o.id = #{orderId} </if>"
            + "ORDER BY o.id DESC LIMIT #{size} OFFSET #{offset}</script>")
    List<Row> findOrders(@Param("orderId") Long orderId, @Param("size") int size, @Param("offset") int offset);

    @Select("SELECT r.id, p.order_id, pr.name || COALESCE(' (' || oi.option_name || ')', '') AS product_name, r.amount, r.reason, r.status, r.requested_at, r.refunded_at "
            + "FROM refund r JOIN payment p ON p.id = r.payment_id "
            + "JOIN order_item oi ON oi.id = r.order_item_id JOIN product pr ON pr.id = oi.product_id "
            + "ORDER BY r.id DESC LIMIT #{size} OFFSET #{offset}")
    List<Refund> findRefunds(@Param("size") int size, @Param("offset") int offset);
}
