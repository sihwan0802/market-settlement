package com.sihwan.market.question;

import com.sihwan.market.review.ReviewMapper;
import java.time.OffsetDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface QuestionMapper {

    String COLUMNS = "q.id, q.product_id, p.name AS product_name, " + ReviewMapper.AUTHOR
            + ", q.content, q.answer, q.created_at, q.answered_at";
    String FROM = " FROM question q JOIN member m ON m.id = q.member_id JOIN product p ON p.id = q.product_id ";

    record Question(long id, long productId, String productName, String author, String content, String answer,
                    OffsetDateTime createdAt, OffsetDateTime answeredAt) {}

    @Insert("INSERT INTO question (product_id, member_id, content) SELECT p.id, m.id, #{content} "
            + "FROM product p, member m WHERE p.id = #{productId} AND p.status <> 'HIDDEN' "
            + "AND m.id = #{memberId} AND m.withdrawn_at IS NULL")
    int insert(@Param("memberId") long memberId, @Param("productId") long productId, @Param("content") String content);

    @Select("SELECT " + COLUMNS + FROM + "WHERE q.product_id = #{productId} "
            + "ORDER BY q.id DESC LIMIT #{size} OFFSET #{offset}")
    List<Question> findByProduct(@Param("productId") long productId, @Param("size") int size, @Param("offset") int offset);

    // 답변 안 한 것부터
    @Select("SELECT " + COLUMNS + FROM + "JOIN seller s ON s.id = p.seller_id WHERE s.member_id = #{memberId} "
            + "ORDER BY (q.answer IS NOT NULL), q.id DESC LIMIT #{size} OFFSET #{offset}")
    List<Question> findForSeller(@Param("memberId") long memberId, @Param("size") int size, @Param("offset") int offset);

    // 본인 가게 상품의 문의에만 답할 수 있다
    @Update("UPDATE question q SET answer = #{answer}, answered_at = now() FROM product p, seller s "
            + "WHERE q.id = #{id} AND p.id = q.product_id AND s.id = p.seller_id AND s.member_id = #{memberId}")
    int answer(@Param("memberId") long memberId, @Param("id") long id, @Param("answer") String answer);
}
