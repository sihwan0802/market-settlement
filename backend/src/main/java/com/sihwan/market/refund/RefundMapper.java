package com.sihwan.market.refund;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RefundMapper {

    @Select("INSERT INTO refund (payment_id, order_item_id, amount, shipping_fee, discount, reason, by_seller, quantity, status) "
            + "VALUES (#{paymentId}, #{orderItemId}, #{amount}, #{shippingFee}, #{discount}, #{reason}, #{bySeller}, #{quantity}, 'REQUESTED') RETURNING id")
    long insertRequested(@Param("paymentId") long paymentId, @Param("orderItemId") long orderItemId,
                         @Param("amount") long amount, @Param("shippingFee") long shippingFee,
                         @Param("discount") long discount, @Param("reason") String reason, @Param("bySeller") boolean bySeller,
                         @Param("quantity") int quantity);

    // 금액이 1원 이상으로 남을 때만 바꾼다
    @Update("UPDATE refund SET amount = amount + #{gap} WHERE id = #{id} AND amount + #{gap} > 0")
    boolean addAmount(@Param("id") long id, @Param("gap") long gap);

    record Line(int quantity, boolean bySeller) {}

    @Select("SELECT quantity, by_seller FROM refund WHERE id = #{id}")
    Line findLine(@Param("id") long id);

    /** 환불했거나 환불 중인 수량. */
    @Select("SELECT COALESCE(sum(quantity), 0) FROM refund WHERE order_item_id = #{itemId} AND status <> 'FAILED'")
    int refundedQuantity(@Param("itemId") long itemId);

    @Select("SELECT COALESCE(sum(quantity), 0) FROM refund WHERE order_item_id = #{itemId} AND status = 'COMPLETED'")
    int completedQuantity(@Param("itemId") long itemId);

    @Update("UPDATE refund SET status = 'COMPLETED', refunded_at = now() WHERE id = #{id} AND status = 'REQUESTED'")
    int markCompleted(@Param("id") long id);

    @Update("UPDATE refund SET status = 'FAILED' WHERE id = #{id} AND status = 'REQUESTED'")
    void markFailed(@Param("id") long id);

    @Select("SELECT NOT EXISTS (SELECT 1 FROM order_item oi WHERE oi.order_id = #{orderId} AND oi.quantity > "
            + "(SELECT COALESCE(sum(r.quantity), 0) FROM refund r WHERE r.order_item_id = oi.id AND r.status = 'COMPLETED'))")
    boolean isFullyRefunded(@Param("orderId") long orderId);

    record Stuck(long id, long paymentId, long orderItemId, long amount, long orderId, String portonePaymentId) {}

    @Select("SELECT r.id, r.payment_id, r.order_item_id, r.amount, p.order_id, p.portone_payment_id "
            + "FROM refund r JOIN payment p ON p.id = r.payment_id "
            + "WHERE r.status = 'REQUESTED' AND r.requested_at < now() - make_interval(mins => #{minutes}) "
            + "ORDER BY r.payment_id, r.id")
    List<Stuck> findStuck(@Param("minutes") int minutes);

    @Select("SELECT count(*) FROM refund WHERE status = 'REQUESTED' AND requested_at < now() - make_interval(mins => #{minutes})")
    int countStuck(@Param("minutes") int minutes);

    @Select("SELECT COALESCE(sum(amount), 0) FROM refund WHERE payment_id = #{paymentId} AND status = 'COMPLETED'")
    long sumCompleted(@Param("paymentId") long paymentId);
}
