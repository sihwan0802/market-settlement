package com.sihwan.market.seller;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface SellerMapper {

    record Application(long id, String email, String storeName, String businessNumber, String representative,
                       String phone, String status, String rejectReason, OffsetDateTime createdAt) {}

    String SELECT = "SELECT s.id, m.email, s.store_name, s.business_number, s.representative, s.phone, s.status, "
            + "s.reject_reason, s.created_at FROM seller s JOIN member m ON m.id = s.member_id ";

    @Insert("INSERT INTO seller (member_id, store_name, business_number, representative, phone, status) "
            + "VALUES (#{memberId}, #{storeName}, #{businessNumber}, #{representative}, #{phone}, 'PENDING')")
    void insertPending(@Param("memberId") long memberId, @Param("storeName") String storeName,
                       @Param("businessNumber") String businessNumber, @Param("representative") String representative,
                       @Param("phone") String phone);

    @Select(SELECT + "WHERE s.member_id = #{memberId}")
    Optional<Application> findByMember(@Param("memberId") long memberId);

    @Select(SELECT + "WHERE s.status = #{status} ORDER BY s.id LIMIT #{size} OFFSET #{offset}")
    List<Application> findByStatus(@Param("status") String status, @Param("size") int size, @Param("offset") long offset);

    // 반려된 신청만 고칠 수 있다. 심사 중인 내용은 바뀌지 않는다
    @Update("UPDATE seller SET store_name = #{storeName}, business_number = #{businessNumber}, "
            + "representative = #{representative}, phone = #{phone}, status = 'PENDING', reject_reason = NULL "
            + "WHERE member_id = #{memberId} AND status = 'REJECTED'")
    int resubmit(@Param("memberId") long memberId, @Param("storeName") String storeName,
                 @Param("businessNumber") String businessNumber, @Param("representative") String representative,
                 @Param("phone") String phone);

    @Update("UPDATE seller SET status = #{status}, reject_reason = #{reason,jdbcType=VARCHAR}, "
            + "reviewed_by = #{adminId}, reviewed_at = now() WHERE id = #{id} AND status = 'PENDING'")
    int review(@Param("id") long id, @Param("status") String status, @Param("reason") String reason,
               @Param("adminId") long adminId);

    // 탈퇴를 막는 이유를 하나 돌려준다. 없으면 비어 있다.
    // 지급 상태는 앱에서 추적하지 않아서(확정까지만) 확정 전 정산만 막는다
    @Select("SELECT CASE "
            + "WHEN EXISTS (SELECT 1 FROM order_item oi JOIN orders o ON o.id = oi.order_id WHERE oi.seller_id = s.id "
            + "  AND o.status IN ('PAID', 'PARTIAL_REFUNDED') AND oi.delivery_status IN ('READY', 'SHIPPED') "
            + "  AND (SELECT COALESCE(sum(r.quantity), 0) FROM refund r WHERE r.order_item_id = oi.id AND r.status <> 'FAILED') < oi.quantity) "
            + "THEN '발송 전이거나 배송 중인 주문이 있습니다' "
            + "WHEN EXISTS (SELECT 1 FROM order_item oi WHERE oi.seller_id = s.id AND oi.delivery_status = 'DELIVERED' "
            + "  AND oi.delivered_at > now() - interval '7 days' "
            + "  AND (SELECT COALESCE(sum(r.quantity), 0) FROM refund r WHERE r.order_item_id = oi.id AND r.status <> 'FAILED') < oi.quantity) "
            + "THEN '수령 후 7일이 지나지 않은 주문이 있습니다(반품·교환 가능 기간)' "
            + "WHEN EXISTS (SELECT 1 FROM return_request rr JOIN order_item oi ON oi.id = rr.order_item_id "
            + "  WHERE oi.seller_id = s.id AND rr.status = 'REQUESTED') THEN '처리 중인 반품·교환이 있습니다' "
            + "WHEN EXISTS (SELECT 1 FROM settlement st WHERE st.seller_id = s.id AND st.status = 'PENDING') "
            + "  OR EXISTS (SELECT 1 FROM order_item oi JOIN payment p ON p.order_id = oi.order_id WHERE oi.seller_id = s.id "
            + "  AND p.status IN ('PAID', 'CANCELED') AND NOT EXISTS (SELECT 1 FROM settlement_item si "
            + "  WHERE si.source_type = 'SALE' AND si.source_id = oi.id)) "
            + "  OR EXISTS (SELECT 1 FROM refund r JOIN order_item oi ON oi.id = r.order_item_id WHERE oi.seller_id = s.id "
            + "  AND r.status = 'COMPLETED' AND NOT EXISTS (SELECT 1 FROM settlement_item si "
            + "  WHERE si.source_type = 'REFUND' AND si.source_id = r.id)) "
            + "THEN '아직 정산에 반영되지 않았거나 확정 전인 정산이 있습니다' END "
            + "FROM seller s WHERE s.member_id = #{memberId}")
    Optional<String> withdrawBlocker(@Param("memberId") long memberId);

    // 거래·정산 기록은 보관해야 해서 가게와 사업자번호는 남기고 연락 정보만 비운다
    @Update("UPDATE seller SET representative = '', phone = '' WHERE member_id = #{memberId}")
    void eraseContact(@Param("memberId") long memberId);

    @Select("SELECT status = 'APPROVED' FROM seller WHERE id = #{id}")
    boolean isApproved(@Param("id") long id);

    @Insert("INSERT INTO notification (member_id, message, link) "
            + "SELECT member_id, #{message}, 'seller-products' FROM seller WHERE id = #{id}")
    void notifySeller(@Param("id") long id, @Param("message") String message);
}
