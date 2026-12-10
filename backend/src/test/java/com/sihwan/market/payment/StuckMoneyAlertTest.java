package com.sihwan.market.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
class StuckMoneyAlertTest {

    @Autowired StuckMoneyAlert alert;
    @Autowired JdbcTemplate jdbc;

    private int adminAlerts(long adminId) {
        return jdbc.queryForObject("SELECT count(*) FROM notification WHERE member_id = ? AND message LIKE ?",
                Integer.class, adminId, StuckMoneyAlert.PREFIX + "%");
    }

    @Test
    void long_stuck_payment_cancel_alerts_admins_once_per_period() {
        long admin = jdbc.queryForObject("INSERT INTO member (email, password_hash, name, role) "
                + "VALUES (?, 'x', 'a', 'ADMIN') RETURNING id", Long.class, UUID.randomUUID() + "@t.com");
        long buyer = jdbc.queryForObject("INSERT INTO member (email, password_hash, name, role) "
                + "VALUES (?, 'x', 'b', 'BUYER') RETURNING id", Long.class, UUID.randomUUID() + "@t.com");
        long order = jdbc.queryForObject("INSERT INTO orders (buyer_id, status, total_amount) "
                + "VALUES (?, 'CANCELED', 1000) RETURNING id", Long.class, buyer);
        String pid = "order-" + order + "-x";
        jdbc.update("INSERT INTO payment (order_id, portone_payment_id, idempotency_key, amount, status, created_at) "
                + "VALUES (?, ?, ?, 1000, 'CANCEL_REQUESTED', now() - interval '2 hours')", order, pid, pid);

        assertTrue(alert.check(60) >= 1);
        assertEquals(1, adminAlerts(admin));

        alert.check(60); // 6시간 안에는 다시 보내지 않는다
        assertEquals(1, adminAlerts(admin));
    }
}
