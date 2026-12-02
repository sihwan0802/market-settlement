package com.sihwan.market.benefit;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface CouponMapper {

    record CouponRow(long id, String code, String name, String discountType, long value, long maxDiscount,
                     long minOrderAmount, OffsetDateTime expiresAt, int maxIssue, int issued, boolean active) {}

    /** 구매자가 가진 쿠폰. id는 member_coupon의 id다. */
    record MyCoupon(long id, String name, String discountType, long value, long maxDiscount, long minOrderAmount,
                    OffsetDateTime expiresAt) {}

    String COLUMNS = "id, code, name, discount_type, value, max_discount, min_order_amount, expires_at, max_issue, issued, active";

    // 만료일은 그날 끝(KST)까지 쓸 수 있다
    @Select("INSERT INTO coupon (code, name, discount_type, value, max_discount, min_order_amount, expires_at, max_issue) "
            + "VALUES (#{code}, #{name}, #{type}, #{value}, #{maxDiscount}, #{minOrderAmount}, "
            + "(#{expiresOn}::date + 1)::timestamp AT TIME ZONE 'Asia/Seoul', #{maxIssue}) RETURNING id")
    long insert(@Param("code") String code, @Param("name") String name, @Param("type") String type,
                @Param("value") long value, @Param("maxDiscount") long maxDiscount,
                @Param("minOrderAmount") long minOrderAmount, @Param("expiresOn") LocalDate expiresOn,
                @Param("maxIssue") int maxIssue);

    @Select("SELECT " + COLUMNS + " FROM coupon ORDER BY id DESC LIMIT 100")
    List<CouponRow> findAll();

    @Update("UPDATE coupon SET active = #{active} WHERE id = #{id}")
    int setActive(@Param("id") long id, @Param("active") boolean active);

    @Select("SELECT " + COLUMNS + " FROM coupon WHERE code = #{code}")
    Optional<CouponRow> findByCode(@Param("code") String code);

    // 남은 수량이 있을 때만 발급 수를 올린다 (확인과 증가를 한 쿼리로)
    @Update("UPDATE coupon SET issued = issued + 1 WHERE id = #{id} AND active AND expires_at > now() "
            + "AND (max_issue = 0 OR issued < max_issue)")
    int issue(@Param("id") long id);

    @Update("INSERT INTO member_coupon (member_id, coupon_id) VALUES (#{memberId}, #{couponId})")
    void give(@Param("memberId") long memberId, @Param("couponId") long couponId);

    String USABLE = "FROM member_coupon mc JOIN coupon c ON c.id = mc.coupon_id "
            + "WHERE mc.status = 'UNUSED' AND c.active AND c.expires_at > now() ";
    String MY_COLUMNS = "SELECT mc.id, c.name, c.discount_type, c.value, c.max_discount, c.min_order_amount, c.expires_at ";

    @Select(MY_COLUMNS + USABLE + "AND mc.member_id = #{memberId} ORDER BY c.expires_at, mc.id")
    List<MyCoupon> findUsable(@Param("memberId") long memberId);

    @Select(MY_COLUMNS + USABLE + "AND mc.member_id = #{memberId} AND mc.id = #{id}")
    Optional<MyCoupon> findUsableOne(@Param("memberId") long memberId, @Param("id") long id);

    @Update("UPDATE member_coupon SET status = 'USED', order_id = #{orderId} "
            + "WHERE id = #{id} AND member_id = #{memberId} AND status = 'UNUSED'")
    int markUsed(@Param("id") long id, @Param("memberId") long memberId, @Param("orderId") long orderId);

    // 결제되지 않고 취소된 주문의 쿠폰은 다시 쓸 수 있다
    @Update("UPDATE member_coupon SET status = 'UNUSED', order_id = NULL WHERE order_id = #{orderId}")
    void restoreByOrder(@Param("orderId") long orderId);
}
