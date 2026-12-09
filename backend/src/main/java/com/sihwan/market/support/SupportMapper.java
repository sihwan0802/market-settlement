package com.sihwan.market.support;

import java.time.OffsetDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface SupportMapper {

    record Notice(long id, String title, String body, OffsetDateTime createdAt) {}

    record Inquiry(long id, String email, String title, String body, String status, String answer,
                   OffsetDateTime answeredAt, OffsetDateTime createdAt) {}

    @Select("SELECT id, title, body, created_at FROM notice ORDER BY id DESC LIMIT #{size} OFFSET #{offset}")
    List<Notice> findNotices(@Param("size") int size, @Param("offset") int offset);

    @Insert("INSERT INTO notice (title, body) VALUES (#{title}, #{body})")
    void insertNotice(@Param("title") String title, @Param("body") String body);

    @Update("UPDATE notice SET title = #{title}, body = #{body} WHERE id = #{id}")
    int updateNotice(@Param("id") long id, @Param("title") String title, @Param("body") String body);

    @Delete("DELETE FROM notice WHERE id = #{id}")
    int deleteNotice(@Param("id") long id);

    @Insert("INSERT INTO inquiry (member_id, title, body) VALUES (#{memberId}, #{title}, #{body})")
    void insertInquiry(@Param("memberId") long memberId, @Param("title") String title, @Param("body") String body);

    @Select("SELECT count(*) FROM inquiry WHERE member_id = #{memberId} AND status = 'OPEN'")
    int countOpen(@Param("memberId") long memberId);

    String INQUIRY = "SELECT i.id, m.email, i.title, i.body, i.status, i.answer, i.answered_at, i.created_at "
            + "FROM inquiry i JOIN member m ON m.id = i.member_id ";

    @Select(INQUIRY + "WHERE i.member_id = #{memberId} ORDER BY i.id DESC LIMIT #{size} OFFSET #{offset}")
    List<Inquiry> findByMember(@Param("memberId") long memberId, @Param("size") int size, @Param("offset") int offset);

    @Select(INQUIRY + "WHERE i.status = #{status} ORDER BY i.id LIMIT #{size} OFFSET #{offset}")
    List<Inquiry> findByStatus(@Param("status") String status, @Param("size") int size, @Param("offset") int offset);

    // 문의한 회원을 돌려준다. 알림을 보낼 대상이다. 이미 답한 문의는 비어 있다
    @Select("UPDATE inquiry SET status = 'ANSWERED', answer = #{answer}, answered_by = #{adminId}, answered_at = now() "
            + "WHERE id = #{id} AND status = 'OPEN' RETURNING member_id")
    List<Long> answer(@Param("id") long id, @Param("answer") String answer, @Param("adminId") long adminId);
}
