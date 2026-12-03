package com.sihwan.market.seller;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface SellerMapper {

    record Application(long id, String email, String storeName, String businessNumber, String representative,
                       String phone, String status, String rejectReason, OffsetDateTime createdAt) {}

    String SELECT = "SELECT s.id, m.email, s.store_name, s.business_number, s.representative, s.phone, s.status, "
            + "s.reject_reason, s.created_at FROM seller s JOIN member m ON m.id = s.member_id ";

    @Insert("INSERT INTO seller (member_id, store_name, business_number, representative, phone, status) "
            + "VALUES (#{memberId}, #{storeName}, #{businessNumber}, #{representative}, #{phone}, 'PENDING')")
    void insertPending(@Param("memberId") long memberId, @Param("storeName") String storeName,
                       @Param("businessNumber") String businessNumber, @Param("representative") String representative,
                       @Param("phone") String phone);

    @Select(SELECT + "WHERE s.member_id = #{memberId}")
    Optional<Application> findByMember(@Param("memberId") long memberId);

    @Select(SELECT + "WHERE s.status = #{status} ORDER BY s.id LIMIT #{size} OFFSET #{offset}")
    List<Application> findByStatus(@Param("status") String status, @Param("size") int size, @Param("offset") long offset);

    // 반려된 신청만 고칠 수 있다. 심사 중인 내용은 바뀌지 않는다
    @Update("UPDATE seller SET store_name = #{storeName}, business_number = #{businessNumber}, "
            + "representative = #{representative}, phone = #{phone}, status = 'PENDING', reject_reason = NULL "
            + "WHERE member_id = #{memberId} AND status = 'REJECTED'")
    int resubmit(@Param("memberId") long memberId, @Param("storeName") String storeName,
                 @Param("businessNumber") String businessNumber, @Param("representative") String representative,
                 @Param("phone") String phone);

    @Update("UPDATE seller SET status = #{status}, reject_reason = #{reason,jdbcType=VARCHAR}, "
            + "reviewed_by = #{adminId}, reviewed_at = now() WHERE id = #{id} AND status = 'PENDING'")
    int review(@Param("id") long id, @Param("status") String status, @Param("reason") String reason,
               @Param("adminId") long adminId);

    @Select("SELECT status = 'APPROVED' FROM seller WHERE id = #{id}")
    boolean isApproved(@Param("id") long id);

    @Insert("INSERT INTO notification (member_id, message, link) "
            + "SELECT member_id, #{message}, 'seller-products' FROM seller WHERE id = #{id}")
    void notifySeller(@Param("id") long id, @Param("message") String message);
}
