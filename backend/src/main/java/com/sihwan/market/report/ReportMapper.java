package com.sihwan.market.report;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ReportMapper {

    record Row(long id, long productId, String productName, String storeName, String reporterEmail, String reason,
               String detail, String status, int reportCount, OffsetDateTime createdAt) {}

    @Insert("INSERT INTO product_report (product_id, reporter_id, reason, detail) "
            + "VALUES (#{productId}, #{reporterId}, #{reason}, #{detail})")
    void insert(@Param("productId") long productId, @Param("reporterId") long reporterId,
                @Param("reason") String reason, @Param("detail") String detail);

    // reportCount: 같은 상품에 들어온 신고 수. 여러 명이 신고한 상품을 먼저 가려내는 데 쓴다
    @Select("SELECT r.id, r.product_id, p.name AS product_name, s.store_name, m.email AS reporter_email, r.reason, "
            + "r.detail, r.status, (SELECT count(*) FROM product_report x WHERE x.product_id = r.product_id)::int AS report_count, "
            + "r.created_at FROM product_report r JOIN product p ON p.id = r.product_id "
            + "JOIN seller s ON s.id = p.seller_id JOIN member m ON m.id = r.reporter_id "
            + "WHERE r.status = #{status} ORDER BY r.id LIMIT #{size} OFFSET #{offset}")
    List<Row> find(@Param("status") String status, @Param("size") int size, @Param("offset") int offset);

    @Select("SELECT product_id FROM product_report WHERE id = #{id} AND status = 'OPEN'")
    Optional<Long> findOpenProduct(@Param("id") long id);

    // 처리한 신고자를 돌려준다. 알림을 보낼 대상이다
    @Select("UPDATE product_report SET status = #{status}, handled_by = #{adminId}, handled_at = now() "
            + "WHERE id = #{id} AND status = 'OPEN' RETURNING reporter_id")
    List<Long> closeOne(@Param("id") long id, @Param("status") String status, @Param("adminId") long adminId);

    @Select("UPDATE product_report SET status = 'RESOLVED', handled_by = #{adminId}, handled_at = now() "
            + "WHERE product_id = #{productId} AND status = 'OPEN' RETURNING reporter_id")
    List<Long> closeAllOfProduct(@Param("productId") long productId, @Param("adminId") long adminId);
}
