package com.sihwan.market.refund;

import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ReturnMapper {

    /** order_item 별칭이 oi일 때, 반품·교환을 신청할 수 있는 배송 상태 */
    String RETURNABLE = "(oi.delivery_status = 'SHIPPED' "
            + "OR (oi.delivery_status = 'DELIVERED' AND oi.delivered_at > now() - interval '7 days'))";

    record Open(long id, long orderId, long itemId, String type, String reason, long returnFee, int quantity) {}

    // 신청할 수 있는 상태일 때만 넣는다. 수량이 없으면 남은 수량 전체. 단순변심이면 신청 시점의 가게 배송비를 반품 배송비로 고정한다
    @Update("INSERT INTO return_request (order_item_id, type, reason, detail, quantity, return_fee) "
            + "SELECT oi.id, #{type}, #{reason}, #{detail}, "
            + "COALESCE(#{quantity,jdbcType=INTEGER}, oi.quantity - (SELECT COALESCE(sum(r.quantity), 0) FROM refund r WHERE r.order_item_id = oi.id AND r.status <> 'FAILED')), "
            + "CASE WHEN #{reason} = 'CHANGE_OF_MIND' THEN s.shipping_fee ELSE 0 END "
            + "FROM order_item oi JOIN orders o ON o.id = oi.order_id JOIN seller s ON s.id = oi.seller_id "
            + "WHERE oi.id = #{itemId} AND oi.order_id = #{orderId} AND o.status IN ('PAID', 'PARTIAL_REFUNDED') "
            + "AND " + RETURNABLE + " "
            + "AND COALESCE(#{quantity,jdbcType=INTEGER}, 1) <= oi.quantity - (SELECT COALESCE(sum(r.quantity), 0) FROM refund r WHERE r.order_item_id = oi.id AND r.status <> 'FAILED') "
            + "AND NOT EXISTS (SELECT 1 FROM refund r WHERE r.order_item_id = oi.id AND r.status = 'REQUESTED')")
    int insert(@Param("orderId") long orderId, @Param("itemId") long itemId, @Param("type") String type,
               @Param("reason") String reason, @Param("detail") String detail, @Param("quantity") Integer quantity);

    // 환불을 처리 중인 신청은 거절하거나 취소할 수 없다
    String NO_REFUND = "AND NOT EXISTS (SELECT 1 FROM refund r WHERE r.order_item_id = return_request.order_item_id "
            + "AND r.status = 'REQUESTED')";

    @Update("UPDATE return_request SET status = 'CANCELED', closed_at = now() "
            + "WHERE order_item_id = #{itemId} AND status = 'REQUESTED' " + NO_REFUND)
    int cancel(@Param("itemId") long itemId);

    @Update("UPDATE return_request SET status = 'REJECTED', reply = #{reply}, closed_at = now() "
            + "WHERE id = #{id} AND status = 'REQUESTED' " + NO_REFUND)
    int reject(@Param("id") long id, @Param("reply") String reply);

    @Update("UPDATE return_request SET status = 'COMPLETED', closed_at = now() "
            + "WHERE order_item_id = #{itemId} AND status = 'REQUESTED'")
    void completeByItem(@Param("itemId") long itemId);

    @Select("SELECT EXISTS (SELECT 1 FROM return_request WHERE order_item_id = #{itemId} AND status = 'REQUESTED')")
    boolean hasOpen(@Param("itemId") long itemId);

    // 불량품은 돌려받아도 다시 팔 수 없다
    @Select("SELECT EXISTS (SELECT 1 FROM return_request WHERE order_item_id = #{itemId} AND status = 'REQUESTED' "
            + "AND reason = 'DEFECT')")
    boolean isReturningDefect(@Param("itemId") long itemId);

    @Select("SELECT rr.id, oi.order_id, oi.id AS item_id, rr.type, rr.reason, rr.return_fee, rr.quantity FROM return_request rr "
            + "JOIN order_item oi ON oi.id = rr.order_item_id JOIN seller s ON s.id = oi.seller_id "
            + "WHERE rr.id = #{id} AND s.member_id = #{memberId}")
    Optional<Open> findOfSeller(@Param("id") long id, @Param("memberId") long memberId);

    // 정지된 판매자는 로그인할 수 없어서 관리자가 대신 처리한다
    String SUSPENDED_SELLER = "FROM return_request rr JOIN order_item oi ON oi.id = rr.order_item_id "
            + "JOIN seller s ON s.id = oi.seller_id JOIN member m ON m.id = s.member_id AND m.suspended_at IS NOT NULL ";

    @Select("SELECT rr.id, oi.order_id, oi.id AS item_id, rr.type, rr.reason, rr.return_fee, rr.quantity "
            + SUSPENDED_SELLER + "WHERE rr.id = #{id}")
    Optional<Open> findOfSuspendedSeller(@Param("id") long id);

    // 관리자에게는 구매자의 배송 정보를 내리지 않는다
    @Select("SELECT rr.id, oi.order_id, '[' || s.store_name || '] ' || oi.product_name || COALESCE(' (' || oi.option_name || ')', '') AS product_name, "
            + "rr.quantity, oi.unit_price * rr.quantity AS amount, rr.type, rr.reason, rr.detail, rr.return_fee, rr.status, rr.reply, "
            + "rr.requested_at, NULL AS recipient, NULL AS phone, NULL AS address "
            + SUSPENDED_SELLER + "WHERE rr.status = 'REQUESTED' ORDER BY rr.id LIMIT #{size} OFFSET #{offset}")
    List<ReturnDtos.SellerReturn> findOfSuspendedSellers(@Param("size") int size, @Param("offset") int offset);

    @Update("UPDATE order_item SET delivery_status = 'SHIPPED', tracking_no = #{trackingNo,jdbcType=VARCHAR}, "
            + "shipped_at = now(), delivered_at = NULL WHERE id = #{itemId}")
    void reship(@Param("itemId") long itemId, @Param("trackingNo") String trackingNo);

    @Select("SELECT rr.id, oi.order_id, oi.product_name || COALESCE(' (' || oi.option_name || ')', '') AS product_name, "
            + "rr.quantity, oi.unit_price * rr.quantity AS amount, rr.type, rr.reason, rr.detail, rr.return_fee, rr.status, rr.reply, "
            + "rr.requested_at, o.recipient, o.phone, o.address "
            + "FROM return_request rr JOIN order_item oi ON oi.id = rr.order_item_id "
            + "JOIN orders o ON o.id = oi.order_id "
            + "JOIN seller s ON s.id = oi.seller_id WHERE s.member_id = #{memberId} "
            + "ORDER BY rr.id DESC LIMIT #{size} OFFSET #{offset}")
    List<ReturnDtos.SellerReturn> findBySeller(@Param("memberId") long memberId, @Param("size") int size,
                                               @Param("offset") int offset);
}
