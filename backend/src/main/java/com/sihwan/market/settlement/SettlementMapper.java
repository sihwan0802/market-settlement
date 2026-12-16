package com.sihwan.market.settlement;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface SettlementMapper {

    // 하루치 판매와 환불을 판매자 구분 없이 한 번에 가져온다
    @Select("SELECT oi.seller_id, oi.id, oi.amount, 0 AS shipping, 'SALE' AS type "
            + "FROM order_item oi JOIN payment p ON p.order_id = oi.order_id "
            + "WHERE p.status IN ('PAID', 'CANCELED') AND p.paid_at >= #{from} AND p.paid_at < #{to} "
            + "UNION ALL SELECT os.seller_id, os.id, os.fee, os.fee, 'SHIPPING' "
            + "FROM order_shipping os JOIN payment p ON p.order_id = os.order_id "
            + "WHERE p.status IN ('PAID', 'CANCELED') AND p.paid_at >= #{from} AND p.paid_at < #{to} "
            + "ORDER BY type, id")
    List<SellerLine> findSales(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to);

    @Select("SELECT oi.seller_id, r.id, r.amount + r.discount, r.shipping_fee, 'REFUND' AS type FROM refund r JOIN order_item oi ON oi.id = r.order_item_id "
            + "WHERE r.status = 'COMPLETED' AND r.refunded_at >= #{from} AND r.refunded_at < #{to} ORDER BY r.id")
    List<SellerLine> findRefunds(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to);

    @Select("SELECT s.id, s.settle_date, s.gross_sales, s.refund_amount, s.fee_rate, s.fee_amount, s.net_amount, s.status, "
            + "s.shipping_amount FROM settlement s JOIN seller se ON se.id = s.seller_id WHERE se.member_id = #{memberId} "
            + "ORDER BY s.settle_date DESC LIMIT 60")
    List<SettlementView> findByMember(@Param("memberId") long memberId);

    @Select("SELECT s.id, se.store_name, s.settle_date, s.gross_sales, s.refund_amount, s.fee_amount, s.net_amount, "
            + "s.status, s.approved_at, s.shipping_amount FROM settlement s JOIN seller se ON se.id = s.seller_id "
            + "ORDER BY s.settle_date DESC, s.id DESC LIMIT #{size} OFFSET #{offset}")
    List<AdminSettlementView> findAll(@Param("size") int size, @Param("offset") int offset);

    @Select("SELECT si.source_type, COALESCE(oi.order_id, os.order_id) AS order_id, "
            + "COALESCE(oi.product_name || COALESCE(' (' || oi.option_name || ')', ''), '배송비') AS product_name, si.amount "
            + "FROM settlement_item si "
            + "LEFT JOIN refund r ON si.source_type = 'REFUND' AND r.id = si.source_id "
            + "LEFT JOIN order_item oi ON oi.id = CASE si.source_type WHEN 'SALE' THEN si.source_id "
            + "  WHEN 'REFUND' THEN r.order_item_id END "
            + "LEFT JOIN order_shipping os ON si.source_type = 'SHIPPING' AND os.id = si.source_id "
            + "WHERE si.settlement_id = #{id} ORDER BY si.id")
    List<SettlementSource> findSources(@Param("id") long id);

    @Select("SELECT status FROM settlement WHERE id = #{id}")
    String findStatus(@Param("id") long id);

    @Update("UPDATE settlement SET status = 'APPROVED', approved_at = now(), approved_by = #{adminId} "
            + "WHERE id = #{id} AND status = 'PENDING'")
    int approve(@Param("id") long id, @Param("adminId") long adminId);

    // 이 정산의 원천(판매, 배송비, 환불)이 나온 결제에 안 닫힌 PG 불일치가 있는가
    @Select("SELECT EXISTS (SELECT 1 FROM settlement_item si "
            + "LEFT JOIN order_item oi ON si.source_type = 'SALE' AND oi.id = si.source_id "
            + "LEFT JOIN order_shipping os ON si.source_type = 'SHIPPING' AND os.id = si.source_id "
            + "LEFT JOIN refund r ON si.source_type = 'REFUND' AND r.id = si.source_id "
            + "JOIN payment p ON p.id = r.payment_id OR p.order_id = COALESCE(oi.order_id, os.order_id) "
            + "JOIN pg_mismatch m ON m.payment_id = p.id AND m.resolved_at IS NULL "
            + "WHERE si.settlement_id = #{id})")
    boolean hasPgMismatch(@Param("id") long id);

    @Select("SELECT id, fee_rate FROM seller")
    List<SellerFee> findFeeRates();

    // 이미 정산된 (판매자, 날짜)면 null을 돌려준다
    @Select("INSERT INTO settlement (seller_id, settle_date, gross_sales, refund_amount, fee_rate, fee_amount, "
            + "net_amount, shipping_amount) "
            + "VALUES (#{sellerId}, #{date}, #{gross}, #{refund}, #{feeRate}, #{fee}, #{net}, #{shipping}) "
            + "ON CONFLICT (seller_id, settle_date) DO NOTHING RETURNING id")
    Long insertIfAbsent(@Param("sellerId") long sellerId, @Param("date") java.time.LocalDate date,
                        @Param("gross") long gross, @Param("refund") long refund,
                        @Param("feeRate") BigDecimal feeRate, @Param("fee") long fee, @Param("net") long net, @Param("shipping") long shipping);

    // 한 문장에 여러 행. 호출하는 쪽에서 너무 길지 않게 나눠 보낸다 (파라미터 수 제한)
    @Update("<script>INSERT INTO settlement_item (settlement_id, source_type, source_id, amount) VALUES "
            + "<foreach collection='lines' item='l' separator=','>(#{settlementId}, #{l.type}, #{l.id}, #{l.amount})</foreach>"
            + "</script>")
    void insertItems(@Param("settlementId") long settlementId, @Param("lines") List<SettlementLine> lines);

    // 날짜(KST) 범위 조건. from, to는 포함이고 비우면 거르지 않는다. 합계를 만들기 전에 범위 밖 원천을 걸러 훑는 양을 줄인다
    String PAID_IN = "<if test='from != null'>AND p.paid_at &gt;= #{from}::date::timestamp AT TIME ZONE 'Asia/Seoul' </if>"
            + "<if test='to != null'>AND p.paid_at &lt; (#{to}::date + 1)::timestamp AT TIME ZONE 'Asia/Seoul' </if>";
    String REFUNDED_IN = "<if test='from != null'>AND r.refunded_at &gt;= #{from}::date::timestamp AT TIME ZONE 'Asia/Seoul' </if>"
            + "<if test='to != null'>AND r.refunded_at &lt; (#{to}::date + 1)::timestamp AT TIME ZONE 'Asia/Seoul' </if>";

    // 저장된 정산을 원천(주문 항목, 환불)에서 다시 계산한 값과 대조해 어긋난 정산 id를 돌려준다.
    // 정산마다 원천을 다시 훑지 않고 (판매자, 날짜)별 합계를 한 번만 만들어 붙인다. 범위를 주면 그 날짜의 정산만 본다
    @Select("<script>WITH sales AS (SELECT oi.seller_id, (p.paid_at AT TIME ZONE 'Asia/Seoul')::date AS d, SUM(oi.amount) AS amt "
            + "  FROM order_item oi JOIN payment p ON p.order_id = oi.order_id "
            + "  WHERE p.status IN ('PAID', 'CANCELED') " + PAID_IN + "GROUP BY 1, 2), "
            + "shipping AS (SELECT os.seller_id, (p.paid_at AT TIME ZONE 'Asia/Seoul')::date AS d, SUM(os.fee) AS amt "
            + "  FROM order_shipping os JOIN payment p ON p.order_id = os.order_id "
            + "  WHERE p.status IN ('PAID', 'CANCELED') " + PAID_IN + "GROUP BY 1, 2), "
            + "refunds AS (SELECT oi.seller_id, (r.refunded_at AT TIME ZONE 'Asia/Seoul')::date AS d, SUM(r.amount + r.discount) AS amt, "
            + "  SUM(r.shipping_fee) AS ship "
            + "  FROM refund r JOIN order_item oi ON oi.id = r.order_item_id "
            + "  WHERE r.status = 'COMPLETED' " + REFUNDED_IN + "GROUP BY 1, 2), "
            + "items AS (SELECT si.settlement_id, SUM(si.amount) AS amt FROM settlement_item si "
            + "  JOIN settlement st ON st.id = si.settlement_id "
            + "  <where><if test='from != null'>st.settle_date &gt;= #{from}</if>"
            + "  <if test='to != null'>AND st.settle_date &lt;= #{to}</if></where> GROUP BY 1) "
            + "SELECT s.id FROM settlement s "
            + "LEFT JOIN sales sa ON sa.seller_id = s.seller_id AND sa.d = s.settle_date "
            + "LEFT JOIN refunds rf ON rf.seller_id = s.seller_id AND rf.d = s.settle_date "
            + "LEFT JOIN shipping sh ON sh.seller_id = s.seller_id AND sh.d = s.settle_date "
            + "LEFT JOIN items i ON i.settlement_id = s.id "
            + "WHERE (s.net_amount + s.fee_amount &lt;&gt; s.gross_sales - s.refund_amount "
            + "OR COALESCE(i.amt, 0) &lt;&gt; s.gross_sales - s.refund_amount "
            + "OR s.gross_sales &lt;&gt; COALESCE(sa.amt, 0) + COALESCE(sh.amt, 0) "
            + "OR s.shipping_amount &lt;&gt; COALESCE(sh.amt, 0) - COALESCE(rf.ship, 0) "
            + "OR s.refund_amount &lt;&gt; COALESCE(rf.amt, 0)) "
            + "<if test='from != null'>AND s.settle_date &gt;= #{from} </if>"
            + "<if test='to != null'>AND s.settle_date &lt;= #{to} </if>"
            + "ORDER BY s.id</script>")
    List<Long> findInconsistentIds(@Param("from") LocalDate from, @Param("to") LocalDate to);

    @Select("SELECT settle_date FROM settlement WHERE id = #{id}")
    LocalDate findSettleDate(@Param("id") long id);

    // 날짜는 KST 기준. 정산 행이 통째로 빠진 경우를 찾는다
    @Select("SELECT a.seller_id, a.d AS date FROM ("
            + " SELECT oi.seller_id, (p.paid_at AT TIME ZONE 'Asia/Seoul')::date AS d "
            + " FROM order_item oi JOIN payment p ON p.order_id = oi.order_id "
            + " WHERE p.status IN ('PAID', 'CANCELED') AND p.paid_at >= #{from} AND p.paid_at < #{to} "
            + " UNION "
            + " SELECT oi.seller_id, (r.refunded_at AT TIME ZONE 'Asia/Seoul')::date "
            + " FROM refund r JOIN order_item oi ON oi.id = r.order_item_id "
            + " WHERE r.status = 'COMPLETED' AND r.refunded_at >= #{from} AND r.refunded_at < #{to}"
            + ") a WHERE NOT EXISTS (SELECT 1 FROM settlement s WHERE s.seller_id = a.seller_id AND s.settle_date = a.d) "
            + "ORDER BY a.d, a.seller_id")
    List<MissingSettlement> findMissing(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to);
}
