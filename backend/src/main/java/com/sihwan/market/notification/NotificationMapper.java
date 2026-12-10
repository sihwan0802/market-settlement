package com.sihwan.market.notification;

import java.time.OffsetDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 알림은 이벤트를 처리하는 트랜잭션 안에서 같이 넣는다 (이벤트는 성공했는데 알림만 빠지는 일이 없게).
 * 받을 사람은 SQL이 이벤트의 주문·상품·정산에서 바로 찾는다.
 */
@Mapper
public interface NotificationMapper {

    record Row(long id, String message, String link, boolean read, OffsetDateTime createdAt) {}

    @Insert("INSERT INTO notification (member_id, message, link) VALUES (#{memberId}, #{message}, #{link})")
    void toMember(@Param("memberId") long memberId, @Param("message") String message, @Param("link") String link);

    // 관리자에게 보낸다. 같은 접두어의 알림을 최근 hours시간 안에 받았으면 다시 보내지 않는다 (경고가 계속 쌓이지 않게)
    @Insert("INSERT INTO notification (member_id, message, link) "
            + "SELECT m.id, #{message}, #{link} FROM member m WHERE m.role = 'ADMIN' AND m.withdrawn_at IS NULL "
            + "AND NOT EXISTS (SELECT 1 FROM notification n WHERE n.member_id = m.id AND n.message LIKE #{prefix} || '%' "
            + "AND n.created_at > now() - make_interval(hours => #{hours}))")
    int toAdminsOnce(@Param("prefix") String prefix, @Param("message") String message, @Param("link") String link,
                     @Param("hours") int hours);

    @Insert("INSERT INTO notification (member_id, message, link) "
            + "SELECT buyer_id, #{message}, #{link} FROM orders WHERE id = #{orderId}")
    void toBuyerOfOrder(@Param("orderId") long orderId, @Param("message") String message, @Param("link") String link);

    @Insert("INSERT INTO notification (member_id, message, link) "
            + "SELECT DISTINCT s.member_id, #{message}, #{link} FROM order_item oi JOIN seller s ON s.id = oi.seller_id "
            + "WHERE oi.order_id = #{orderId}")
    void toSellersOfOrder(@Param("orderId") long orderId, @Param("message") String message, @Param("link") String link);

    @Insert("INSERT INTO notification (member_id, message, link) "
            + "SELECT s.member_id, #{message}, #{link} FROM order_item oi JOIN seller s ON s.id = oi.seller_id "
            + "WHERE oi.id = #{itemId}")
    void toSellerOfItem(@Param("itemId") long itemId, @Param("message") String message, @Param("link") String link);

    @Insert("INSERT INTO notification (member_id, message, link) "
            + "SELECT s.member_id, #{message}, #{link} FROM product p JOIN seller s ON s.id = p.seller_id "
            + "WHERE p.id = #{productId}")
    void toSellerOfProduct(@Param("productId") long productId, @Param("message") String message, @Param("link") String link);

    @Insert("INSERT INTO notification (member_id, message, link) "
            + "SELECT s.member_id, #{message}, #{link} FROM settlement st JOIN seller s ON s.id = st.seller_id "
            + "WHERE st.id = #{settlementId}")
    void toSellerOfSettlement(@Param("settlementId") long settlementId, @Param("message") String message,
                              @Param("link") String link);

    @Insert("INSERT INTO notification (member_id, message, link) "
            + "SELECT q.member_id, #{message}, 'product/' || q.product_id FROM question q WHERE q.id = #{questionId}")
    void toAsker(@Param("questionId") long questionId, @Param("message") String message);

    @Select("SELECT id, message, link, read_at IS NOT NULL AS read, created_at FROM notification "
            + "WHERE member_id = #{memberId} ORDER BY id DESC LIMIT #{size} OFFSET #{offset}")
    List<Row> findByMember(@Param("memberId") long memberId, @Param("size") int size, @Param("offset") int offset);

    @Select("SELECT COUNT(*) FROM notification WHERE member_id = #{memberId} AND read_at IS NULL")
    long unreadCount(@Param("memberId") long memberId);

    // 남의 알림은 바뀌지 않는다 (member_id 조건)
    @Update("UPDATE notification SET read_at = now() WHERE id = #{id} AND member_id = #{memberId} AND read_at IS NULL")
    int markRead(@Param("memberId") long memberId, @Param("id") long id);

    @Update("UPDATE notification SET read_at = now() WHERE member_id = #{memberId} AND read_at IS NULL")
    int markAllRead(@Param("memberId") long memberId);

    @Delete("DELETE FROM notification WHERE read_at < now() - interval '30 days'")
    int deleteOldRead();

    // 만료까지 3일 안으로 남은, 아직 안 쓴 쿠폰. 쿠폰마다 한 번만 알린다
    @Insert("WITH due AS (UPDATE member_coupon mc SET expiry_notified = TRUE FROM coupon c "
            + "WHERE c.id = mc.coupon_id AND mc.status = 'UNUSED' AND NOT mc.expiry_notified AND c.active "
            + "AND c.expires_at > now() AND c.expires_at < now() + interval '3 days' "
            + "RETURNING mc.member_id, c.name) "
            + "INSERT INTO notification (member_id, message, link) "
            + "SELECT member_id, '쿠폰 ' || name || '이(가) 곧 만료됩니다', 'mypage' FROM due")
    int notifyExpiringCoupons();
}
