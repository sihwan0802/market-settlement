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

    // XML 스크립트 쿼리에서도 쓰므로 < 를 쓰지 않는다
    // 이 시각 이후에 결제한 주문은 수령확인일에 정산하고, 그 전 주문은 결제일에 정산한다 (확정된 과거 정산과 겹치지 않게)
    String CUTOVER = "TIMESTAMPTZ '2026-12-18 00:00+09'";
    // 상품이 정산에 잡히는 시각. 수령확인 전이면 null이라 아직 잡히지 않는다
    String SALE_AT = "(CASE WHEN p.paid_at >= " + CUTOVER + " THEN oi.delivered_at ELSE p.paid_at END)";
    // 배송비는 같은 판매자 상품 중 가장 먼저 수령확인된 때
    String SHIP_AT = "(CASE WHEN p.paid_at >= " + CUTOVER + " THEN (SELECT min(x.delivered_at) FROM order_item x "
            + "WHERE x.order_id = os.order_id AND x.seller_id = os.seller_id) ELSE p.paid_at END)";
    // 환불은 정산에 잡힌 적 있는 상품일 때만 뺀다. 수령확인 전에 환불한 상품은 매출로 잡힌 적이 없다. pr은 환불한 결제
    String REFUND_SETTLED = "((pr.paid_at >= " + CUTOVER + ") IS NOT TRUE OR oi.delivered_at IS NOT NULL)";

    // 하루치 판매와 환불을 판매자 구분 없이 한 번에 가져온다
    @Select("SELECT oi.seller_id, oi.id, oi.amount, 0 AS shipping, 'SALE' AS type "
            + "FROM order_item oi JOIN payment p ON p.order_id = oi.order_id "
            + "WHERE p.status IN ('PAID', 'CANCELED') AND " + SALE_AT + " >= #{from} AND " + SALE_AT + " < #{to} "
            + "UNION ALL SELECT os.seller_id, os.id, os.fee, os.fee, 'SHIPPING' "
            + "FROM order_shipping os JOIN payment p ON p.order_id = os.order_id "
            + "WHERE p.status IN ('PAID', 'CANCELED') AND " + SHIP_AT + " >= #{from} AND " + SHIP_AT + " < #{to} "
            + "ORDER BY type, id")
    List<SellerLine> findSales(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to);

    @Select("SELECT oi.seller_id, r.id, r.amount + r.discount, r.shipping_fee, 'REFUND' AS type FROM refund r JOIN order_item oi ON oi.id = r.order_item_id "
            + "JOIN payment pr ON pr.id = r.payment_id "
            + "WHERE r.status = 'COMPLETED' AND " + REFUND_SETTLED + " AND r.refunded_at >= #{from} AND r.refunded_at < #{to} ORDER BY r.id")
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
    String SALE_IN = "<if test='from != null'>AND " + SALE_AT + " &gt;= #{from}::date::timestamp AT TIME ZONE 'Asia/Seoul' </if>"
            + "<if test='to != null'>AND " + SALE_AT + " &lt; (#{to}::date + 1)::timestamp AT TIME ZONE 'Asia/Seoul' </if>";
    String SHIP_IN = "<if test='from != null'>AND " + SHIP_AT + " &gt;= #{from}::date::timestamp AT TIME ZONE 'Asia/Seoul' </if>"
            + "<if test='to != null'>AND " + SHIP_AT + " &lt; (#{to}::date + 1)::timestamp AT TIME ZONE 'Asia/Seoul' </if>";
    String REFUNDED_IN = "<if test='from != null'>AND r.refunded_at &gt;= #{from}::date::timestamp AT TIME ZONE 'Asia/Seoul' </if>"
            + "<if test='to != null'>AND r.refunded_at &lt; (#{to}::date + 1)::timestamp AT TIME ZONE 'Asia/Seoul' </if>";

    // 저장된 정산을 원천(주문 항목, 환불)에서 다시 계산한 값과 대조해 어긋난 정산 id를 돌려준다.
    // 정산마다 원천을 다시 훑지 않고 (판매자, 날짜)별 합계를 한 번만 만들어 붙인다. 범위를 주면 그 날짜의 정산만 본다
    @Select("<script>WITH sales AS (SELECT oi.seller_id, (" + SALE_AT + " AT TIME ZONE 'Asia/Seoul')::date AS d, SUM(oi.amount) AS amt "
            + "  FROM order_item oi JOIN payment p ON p.order_id = oi.order_id "
            + "  WHERE p.status IN ('PAID', 'CANCELED') AND " + SALE_AT + " IS NOT NULL " + SALE_IN + "GROUP BY 1, 2), "
            + "shipping AS (SELECT os.seller_id, (" + SHIP_AT + " AT TIME ZONE 'Asia/Seoul')::date AS d, SUM(os.fee) AS amt "
            + "  FROM order_shipping os JOIN payment p ON p.order_id = os.order_id "
            + "  WHERE p.status IN ('PAID', 'CANCELED') AND " + SHIP_AT + " IS NOT NULL " + SHIP_IN + "GROUP BY 1, 2), "
            + "refunds AS (SELECT oi.seller_id, (r.refunded_at AT TIME ZONE 'Asia/Seoul')::date AS d, SUM(r.amount + r.discount) AS amt, "
            + "  SUM(r.shipping_fee) AS ship "
            + "  FROM refund r JOIN order_item oi ON oi.id = r.order_item_id JOIN payment pr ON pr.id = r.payment_id "
            + "  WHERE r.status = 'COMPLETED' AND " + REFUND_SETTLED + " " + REFUNDED_IN + "GROUP BY 1, 2), "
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
            + " SELECT oi.seller_id, (" + SALE_AT + " AT TIME ZONE 'Asia/Seoul')::date AS d "
            + " FROM order_item oi JOIN payment p ON p.order_id = oi.order_id "
            + " WHERE p.status IN ('PAID', 'CANCELED') AND " + SALE_AT + " >= #{from} AND " + SALE_AT + " < #{to} "
            + " UNION "
            + " SELECT os.seller_id, (" + SHIP_AT + " AT TIME ZONE 'Asia/Seoul')::date "
            + " FROM order_shipping os JOIN payment p ON p.order_id = os.order_id "
            + " WHERE p.status IN ('PAID', 'CANCELED') AND " + SHIP_AT + " >= #{from} AND " + SHIP_AT + " < #{to} "
            + " UNION "
            + " SELECT oi.seller_id, (r.refunded_at AT TIME ZONE 'Asia/Seoul')::date "
            + " FROM refund r JOIN order_item oi ON oi.id = r.order_item_id JOIN payment pr ON pr.id = r.payment_id "
            + " WHERE r.status = 'COMPLETED' AND " + REFUND_SETTLED + " AND r.refunded_at >= #{from} AND r.refunded_at < #{to}"
            + ") a WHERE NOT EXISTS (SELECT 1 FROM settlement s WHERE s.seller_id = a.seller_id AND s.settle_date = a.d) "
            + "ORDER BY a.d, a.seller_id")
    List<MissingSettlement> findMissing(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to);
}
