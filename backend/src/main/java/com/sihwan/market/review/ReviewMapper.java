package com.sihwan.market.review;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ReviewMapper {

    // 작성자 이름은 첫 글자만 내보낸다
    String AUTHOR = "CASE WHEN m.withdrawn_at IS NULL THEN left(m.name, 1) || '**' ELSE '탈퇴회원' END AS author";

    record Review(long id, String author, int rating, String content, OffsetDateTime createdAt, String photoIds) {}

    record Photo(String contentType, byte[] data) {}

    record Summary(double average, long count) {}

    // 본인이 산 항목이고 수령확인까지 끝났으며 전부 환불되지는 않은 경우에만 한 건이 들어간다
    @Select("INSERT INTO review (order_item_id, product_id, member_id, rating, content) "
            + "SELECT oi.id, oi.product_id, o.buyer_id, #{rating}, #{content} FROM order_item oi "
            + "JOIN orders o ON o.id = oi.order_id JOIN member m ON m.id = o.buyer_id AND m.withdrawn_at IS NULL "
            + "WHERE oi.id = #{itemId} AND o.id = #{orderId} AND o.buyer_id = #{memberId} "
            + "AND oi.delivery_status = 'DELIVERED' AND oi.quantity > "
            + "(SELECT COALESCE(sum(rf.quantity), 0) FROM refund rf WHERE rf.order_item_id = oi.id AND rf.status = 'COMPLETED') RETURNING id")
    Long insert(@Param("memberId") long memberId, @Param("orderId") long orderId, @Param("itemId") long itemId,
               @Param("rating") int rating, @Param("content") String content);

    @Delete("DELETE FROM review r USING order_item oi WHERE oi.id = r.order_item_id AND oi.order_id = #{orderId} "
            + "AND r.order_item_id = #{itemId} AND r.member_id = #{memberId}")
    int delete(@Param("memberId") long memberId, @Param("orderId") long orderId, @Param("itemId") long itemId);

    @Select("SELECT EXISTS (SELECT 1 FROM order_item oi JOIN orders o ON o.id = oi.order_id "
            + "WHERE oi.id = #{itemId} AND o.id = #{orderId} AND o.buyer_id = #{memberId})")
    boolean owns(@Param("memberId") long memberId, @Param("orderId") long orderId, @Param("itemId") long itemId);

    @Select("<script>SELECT r.id, " + AUTHOR + ", r.rating, r.content, r.created_at, "
            + "COALESCE((SELECT string_agg(ri.id::text, ',' ORDER BY ri.id) FROM review_image ri WHERE ri.review_id = r.id), '') "
            + "AS photo_ids FROM review r "
            + "JOIN member m ON m.id = r.member_id WHERE r.product_id = #{productId} "
            + "<if test='photoOnly'>AND EXISTS (SELECT 1 FROM review_image ri WHERE ri.review_id = r.id) </if>"
            + "ORDER BY <choose>"
            + "<when test='sort.name() == \"RATING_HIGH\"'>r.rating DESC, </when>"
            + "<when test='sort.name() == \"RATING_LOW\"'>r.rating, </when>"
            + "</choose> r.id DESC LIMIT #{size} OFFSET #{offset}</script>")
    List<Review> findByProduct(@Param("productId") long productId, @Param("sort") ReviewSort sort,
                               @Param("photoOnly") boolean photoOnly, @Param("size") int size, @Param("offset") int offset);

    @Insert("INSERT INTO review_image (review_id, content_type, data) VALUES (#{reviewId}, #{type}, #{data})")
    void insertPhoto(@Param("reviewId") long reviewId, @Param("type") String type, @Param("data") byte[] data);

    @Select("SELECT content_type, data FROM review_image WHERE id = #{id}")
    Optional<Photo> findPhoto(@Param("id") long id);

    // 볼 때마다 집계한다. 리뷰가 많아지면 상품에 합계와 건수를 저장
    @Select("SELECT COALESCE(round(avg(rating), 1), 0)::float8 AS average, count(*) AS count "
            + "FROM review WHERE product_id = #{productId}")
    Summary summary(@Param("productId") long productId);
}
