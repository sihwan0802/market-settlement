package com.sihwan.market.payment;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ReconciliationMapper {

    record Target(long id, String portonePaymentId, long amount) {}

    /** refunded: 완료된 환불 합계. busy: 처리 중인 환불이 있어 아직 맞춰 볼 수 없다 */
    record Refunded(long refunded, boolean busy) {}

    record Mismatch(long id, long orderId, String portonePaymentId, String type, long dbAmount, Long pgAmount,
                    OffsetDateTime foundAt, OffsetDateTime resolvedAt, String memo) {}

    // 최근 days일 안에 결제나 환불이 있었거나, 아직 안 닫힌 불일치가 있는 결제
    @Select("SELECT p.id, p.portone_payment_id, p.amount FROM payment p WHERE p.paid_at IS NOT NULL AND ("
            + "p.paid_at > now() - make_interval(days => #{days}) "
            + "OR EXISTS (SELECT 1 FROM refund r WHERE r.payment_id = p.id AND r.refunded_at > now() - make_interval(days => #{days})) "
            + "OR EXISTS (SELECT 1 FROM pg_mismatch m WHERE m.payment_id = p.id AND m.resolved_at IS NULL)) "
            + "ORDER BY p.id")
    List<Target> findTargets(@Param("days") int days);

    @Select("SELECT COALESCE(sum(amount) FILTER (WHERE status = 'COMPLETED'), 0) AS refunded, "
            + "COALESCE(bool_or(status = 'REQUESTED'), FALSE) AS busy FROM refund WHERE payment_id = #{paymentId}")
    Refunded findRefunded(@Param("paymentId") long paymentId);

    // 관리자가 같은 금액으로 이미 확인한 건은 다시 올리지 않는다. 바뀐 행이 있으면 1
    @Insert("INSERT INTO pg_mismatch (payment_id, type, db_amount, pg_amount) "
            + "SELECT #{paymentId}, #{type}, #{db}, #{pg,jdbcType=BIGINT} WHERE NOT EXISTS (SELECT 1 FROM pg_mismatch "
            + "WHERE resolved_by IS NOT NULL AND payment_id = #{paymentId} AND type = #{type} AND db_amount = #{db} "
            + "AND pg_amount IS NOT DISTINCT FROM #{pg,jdbcType=BIGINT}) "
            + "ON CONFLICT (payment_id, type) WHERE resolved_at IS NULL "
            + "DO UPDATE SET db_amount = EXCLUDED.db_amount, pg_amount = EXCLUDED.pg_amount")
    int record(@Param("paymentId") long paymentId, @Param("type") String type, @Param("db") long db, @Param("pg") Long pg);

    @Select("SELECT p.order_id FROM pg_mismatch m JOIN payment p ON p.id = m.payment_id "
            + "WHERE m.id = #{id} AND m.type = 'CANCELLED' AND m.resolved_at IS NULL")
    Optional<Long> findOpenCancelledOrder(@Param("id") long id);

    @Update("UPDATE pg_mismatch SET resolved_at = now(), memo = '다시 맞춰 보니 일치' "
            + "WHERE payment_id = #{paymentId} AND resolved_at IS NULL")
    void closeMatched(@Param("paymentId") long paymentId);

    @Update("UPDATE pg_mismatch SET resolved_at = now(), resolved_by = #{adminId}, memo = #{memo} "
            + "WHERE id = #{id} AND resolved_at IS NULL")
    int resolve(@Param("id") long id, @Param("adminId") long adminId, @Param("memo") String memo);

    // 열린 것 먼저, 최근 100건
    @Select("SELECT m.id, p.order_id, p.portone_payment_id, m.type, m.db_amount, m.pg_amount, m.found_at, m.resolved_at, m.memo "
            + "FROM pg_mismatch m JOIN payment p ON p.id = m.payment_id "
            + "ORDER BY (m.resolved_at IS NULL) DESC, m.id DESC LIMIT 100")
    List<Mismatch> findRecent();
}
