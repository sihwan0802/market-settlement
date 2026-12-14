package com.sihwan.market.benefit;

import java.time.OffsetDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface PointMapper {

    record Entry(long amount, String type, OffsetDateTime createdAt) {}

    @Select("SELECT points FROM member WHERE id = #{memberId}")
    long balance(@Param("memberId") long memberId);

    // 확인과 차감을 한 쿼리로. 0이면 잔액 부족
    @Update("UPDATE member SET points = points - #{amount} WHERE id = #{memberId} AND points >= #{amount}")
    int spend(@Param("memberId") long memberId, @Param("amount") long amount);

    @Update("UPDATE member SET points = points + #{amount} WHERE id = #{memberId}")
    void add(@Param("memberId") long memberId, @Param("amount") long amount);

    // 이미 쓴 적립금은 회수할 수 없어서 잔액까지만 뺀다
    @Update("UPDATE member SET points = GREATEST(points - #{amount}, 0) WHERE id = #{memberId}")
    void take(@Param("memberId") long memberId, @Param("amount") long amount);

    @Update("INSERT INTO point_history (member_id, amount, type, order_id) VALUES (#{memberId}, #{amount}, #{type}, #{orderId})")
    void record(@Param("memberId") long memberId, @Param("amount") long amount, @Param("type") String type,
                @Param("orderId") long orderId);

    @Select("SELECT amount, type, created_at FROM point_history WHERE member_id = #{memberId} ORDER BY id DESC LIMIT 30")
    List<Entry> history(@Param("memberId") long memberId);

    // 수령확인을 다시 해도(교환 재발송) 두 번 적립되지 않게, 아직 적립 전일 때만 기록한다
    @Update("UPDATE order_item SET points_earned = #{amount} WHERE id = #{itemId} AND points_earned = 0")
    int claimEarn(@Param("itemId") long itemId, @Param("amount") long amount);

    @Update("UPDATE order_item SET points_earned = points_earned - #{amount} WHERE id = #{itemId}")
    void reduceEarned(@Param("itemId") long itemId, @Param("amount") long amount);

    @Select("SELECT points_earned FROM order_item WHERE id = #{itemId}")
    long earnedOf(@Param("itemId") long itemId);

    // 결제 전에 취소된 주문이 쓴 적립금을 돌려준다
    @Update("UPDATE member SET points = points + o.points_used FROM orders o "
            + "WHERE o.id = #{orderId} AND o.buyer_id = member.id AND o.points_used > 0")
    int restoreUnpaid(@Param("orderId") long orderId);

    @Update("INSERT INTO point_history (member_id, amount, type, order_id) "
            + "SELECT buyer_id, points_used, 'RESTORE', id FROM orders WHERE id = #{orderId} AND points_used > 0")
    void recordRestoreUnpaid(@Param("orderId") long orderId);
}
