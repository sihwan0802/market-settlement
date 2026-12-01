package com.sihwan.market.review;

import java.time.OffsetDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ReviewMapper {

    // 작성자 이름은 첫 글자만 내보낸다
    String AUTHOR = "CASE WHEN m.withdrawn_at IS NULL THEN left(m.name, 1) || '**' ELSE '탈퇴회원' END AS author";

    record Review(long id, String author, int rating, String content, OffsetDateTime createdAt) {}

    record Summary(double average, long count) {}

    // 본인이 산 항목이고 수령확인까지 끝난 경우에만 한 건이 들어간다
    @Insert("INSERT INTO review (order_item_id, product_id, member_id, rating, content) "
            + "SELECT oi.id, oi.product_id, o.buyer_id, #{rating}, #{content} FROM order_item oi "
            + "JOIN orders o ON o.id = oi.order_id JOIN member m ON m.id = o.buyer_id AND m.withdrawn_at IS NULL "
            + "WHERE oi.id = #{itemId} AND o.id = #{orderId} AND o.buyer_id = #{memberId} "
            + "AND oi.delivery_status = 'DELIVERED'")
    int insert(@Param("memberId") long memberId, @Param("orderId") long orderId, @Param("itemId") long itemId,
               @Param("rating") int rating, @Param("content") String content);

    @Delete("DELETE FROM review r USING order_item oi WHERE oi.id = r.order_item_id AND oi.order_id = #{orderId} "
            + "AND r.order_item_id = #{itemId} AND r.member_id = #{memberId}")
    int delete(@Param("memberId") long memberId, @Param("orderId") long orderId, @Param("itemId") long itemId);

    @Select("SELECT EXISTS (SELECT 1 FROM order_item oi JOIN orders o ON o.id = oi.order_id "
            + "WHERE oi.id = #{itemId} AND o.id = #{orderId} AND o.buyer_id = #{memberId})")
    boolean owns(@Param("memberId") long memberId, @Param("orderId") long orderId, @Param("itemId") long itemId);

    @Select("SELECT r.id, " + AUTHOR + ", r.rating, r.content, r.created_at FROM review r "
            + "JOIN member m ON m.id = r.member_id WHERE r.product_id = #{productId} "
            + "ORDER BY r.id DESC LIMIT #{size} OFFSET #{offset}")
    List<Review> findByProduct(@Param("productId") long productId, @Param("size") int size, @Param("offset") int offset);

    // ponytail: 볼 때마다 집계한다. 리뷰가 많아지면 상품에 합계와 건수를 저장
    @Select("SELECT COALESCE(round(avg(rating), 1), 0)::float8 AS average, count(*) AS count "
            + "FROM review WHERE product_id = #{productId}")
    Summary summary(@Param("productId") long productId);
}
