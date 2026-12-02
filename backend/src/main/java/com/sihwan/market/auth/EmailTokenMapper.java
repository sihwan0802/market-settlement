package com.sihwan.market.auth;

import java.util.Optional;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface EmailTokenMapper {

    @Insert("INSERT INTO email_token (member_id, type, token_hash, expires_at) "
            + "VALUES (#{memberId}, #{type}, #{hash}, now() + make_interval(mins => #{minutes}))")
    void insert(@Param("memberId") long memberId, @Param("type") String type, @Param("hash") String hash,
                @Param("minutes") int minutes);

    // 확인과 사용 표시를 한 문장으로. 같은 링크를 두 번 쓰거나 만료됐으면 비어 있다
    @Select("UPDATE email_token SET used_at = now() WHERE token_hash = #{hash} AND type = #{type} "
            + "AND used_at IS NULL AND expires_at > now() RETURNING member_id")
    Optional<Long> consume(@Param("hash") String hash, @Param("type") String type);

    // 새 링크를 만들면 이전 링크는 못 쓰게 한다
    @Update("UPDATE email_token SET used_at = now() WHERE member_id = #{memberId} AND type = #{type} AND used_at IS NULL")
    void invalidate(@Param("memberId") long memberId, @Param("type") String type);

    // 메일 폭탄 방지: 1분 안에 이미 보냈는가
    @Select("SELECT EXISTS (SELECT 1 FROM email_token WHERE member_id = #{memberId} AND type = #{type} "
            + "AND created_at > now() - interval '1 minute')")
    boolean sentRecently(@Param("memberId") long memberId, @Param("type") String type);
}
