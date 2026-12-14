package com.sihwan.market.member;

import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface MemberMapper {

    @Select("INSERT INTO member (email, password_hash, name, role) "
            + "VALUES (#{email}, #{passwordHash}, #{name}, #{role}) RETURNING id")
    long insertMember(@Param("email") String email, @Param("passwordHash") String passwordHash,
                      @Param("name") String name, @Param("role") String role);

    @Select("INSERT INTO seller (member_id, store_name) VALUES (#{memberId}, #{storeName}) RETURNING id")
    long insertSeller(@Param("memberId") long memberId, @Param("storeName") String storeName);

    @Select("SELECT id, email, password_hash, name, role FROM member WHERE email = #{email}")
    Optional<Member> findByEmail(@Param("email") String email);

    @Select("SELECT id, email, password_hash, name, role FROM member WHERE id = #{id} AND withdrawn_at IS NULL")
    Optional<Member> findActiveById(@Param("id") long id);

    @Select("SELECT m.id, m.email, m.password_hash, m.name, m.role FROM member m "
            + "JOIN member_oauth o ON o.member_id = m.id WHERE o.provider = #{provider} "
            + "AND o.provider_user_id = #{providerUserId} AND m.withdrawn_at IS NULL")
    Optional<Member> findByOauth(@Param("provider") String provider, @Param("providerUserId") String providerUserId);

    @Insert("INSERT INTO member_oauth (member_id, provider, provider_user_id) VALUES (#{memberId}, #{provider}, #{providerUserId})")
    void insertOauth(@Param("memberId") long memberId, @Param("provider") String provider,
                     @Param("providerUserId") String providerUserId);

    @Select("SELECT provider FROM member_oauth WHERE member_id = #{memberId} ORDER BY provider")
    List<String> findProviders(@Param("memberId") long memberId);

    @Delete("DELETE FROM member_oauth WHERE member_id = #{memberId}")
    void deleteOauth(@Param("memberId") long memberId);

    @Select("SELECT email_verified FROM member WHERE id = #{id}")
    boolean isVerified(@Param("id") long id);

    @Update("UPDATE member SET email_verified = TRUE WHERE id = #{id}")
    void markVerified(@Param("id") long id);

    // 비밀번호를 바꾸는 길(변경, 메일 재설정)이 모두 여기를 지나므로 이전에 발급한 토큰이 한 번에 막힌다
    @Update("UPDATE member SET password_hash = #{hash}, token_version = token_version + 1 "
            + "WHERE id = #{id} AND withdrawn_at IS NULL")
    int updatePassword(@Param("id") long id, @Param("hash") String hash);

    // 로그아웃: 이전에 발급한 토큰(다른 기기 포함)을 모두 못 쓰게 한다
    @Update("UPDATE member SET token_version = token_version + 1 WHERE id = #{id}")
    void bumpTokenVersion(@Param("id") long id);

    @Select("SELECT suspended_at IS NOT NULL FROM member WHERE id = #{id}")
    boolean isSuspended(@Param("id") long id);

    /** 탈퇴했거나 정지된 회원은 비어 있다. 토큰을 검사할 때 요청마다 부른다 */
    @Select("SELECT token_version FROM member WHERE id = #{id} AND withdrawn_at IS NULL AND suspended_at IS NULL")
    Optional<Integer> activeTokenVersion(@Param("id") long id);

    @Select("SELECT EXISTS (SELECT 1 FROM orders o JOIN order_item oi ON oi.order_id = o.id "
            + "WHERE o.buyer_id = #{id} AND o.status IN ('PAID', 'PARTIAL_REFUNDED') AND o.recipient IS NOT NULL "
            + "AND oi.delivery_status = 'READY' "
            + "AND (SELECT COALESCE(sum(r.quantity), 0) FROM refund r WHERE r.order_item_id = oi.id AND r.status <> 'FAILED') < oi.quantity)")
    boolean hasUnshippedOrder(@Param("id") long id);

    @Update("UPDATE orders SET recipient = NULL, phone = NULL, address = NULL WHERE buyer_id = #{id}")
    void eraseShipping(@Param("id") long id);

    // 행은 지우지 않고 개인정보만 비운다. 과거 주문, 결제, 정산은 member_id로 계속 이어진다
    @Update("UPDATE member SET email = 'withdrawn-' || id || '@withdrawn.invalid', name = '탈퇴회원', "
            + "password_hash = '!', withdrawn_at = now() WHERE id = #{id} AND withdrawn_at IS NULL")
    int withdraw(@Param("id") long id);
}
