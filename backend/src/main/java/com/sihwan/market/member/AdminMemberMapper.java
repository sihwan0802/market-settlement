package com.sihwan.market.member;

import java.time.OffsetDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface AdminMemberMapper {

    record Row(long id, String email, String name, String role, OffsetDateTime suspendedAt, String suspendReason,
               OffsetDateTime createdAt) {}

    @Select("<script>SELECT id, email, name, role, suspended_at, suspend_reason, created_at FROM member "
            + "WHERE withdrawn_at IS NULL <if test='pattern != null'>AND (email ILIKE #{pattern} OR name ILIKE #{pattern}) </if>"
            + "ORDER BY id DESC LIMIT #{size} OFFSET #{offset}</script>")
    List<Row> find(@Param("pattern") String pattern, @Param("size") int size, @Param("offset") int offset);

    // 관리자는 정지할 수 없다
    @Update("UPDATE member SET suspended_at = now(), suspend_reason = #{reason} "
            + "WHERE id = #{id} AND withdrawn_at IS NULL AND suspended_at IS NULL AND role <> 'ADMIN'")
    int suspend(@Param("id") long id, @Param("reason") String reason);

    @Update("UPDATE member SET suspended_at = NULL, suspend_reason = NULL WHERE id = #{id} AND suspended_at IS NOT NULL")
    int unsuspend(@Param("id") long id);
}
