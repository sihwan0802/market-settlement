package com.sihwan.market.settlement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sihwan.market.payment.PortOneClient;
import com.sihwan.market.payment.PortOnePayment;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** PG 대사와 정산 확정 차단. */
@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class ReconciliationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @MockitoBean PortOneClient portOne;

    private JsonNode send(MockHttpServletRequestBuilder req, String token, String body, int expected) throws Exception {
        if (token != null) {
            req.header("Authorization", token);
        }
        String res = mvc.perform(req.contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
        return res.isEmpty() ? null : json.readTree(res);
    }

    private String login(String role) throws Exception {
        String email = UUID.randomUUID() + "@test.com";
        if ("ADMIN".equals(role)) {
            jdbc.update("INSERT INTO member (email, password_hash, name, role) VALUES (?, ?, 'a', 'ADMIN')",
                    email, encoder.encode("password123"));
        } else {
            send(post("/api/auth/signup"), null,
                    "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"%s\",\"storeName\":\"s\"}"
                            .formatted(email, role), 201);
        }
        return "Bearer " + send(post("/api/auth/login"), null,
                "{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email), 200).get("accessToken").asString();
    }

    @Test
    void cancel_made_outside_blocks_settlement_until_admin_confirms() throws Exception {
        // 다른 테스트가 남긴 결제는 조회 실패로 넘긴다
        doThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY)).when(portOne).get(anyString());
        String seller = login("SELLER");
        String buyer = login("BUYER");
        String admin = login("ADMIN");
        long product = send(post("/api/products"), seller, "{\"name\":\"p\",\"price\":1000,\"stock\":5,\"flashSale\":false}", 201)
                .get("id").asLong();
        long orderId = send(post("/api/orders"), buyer, "{\"items\":[{\"productId\":%d,\"quantity\":1}]}".formatted(product), 201)
                .get("id").asLong();
        String paymentId = "order-" + orderId + "-recon";
        pg(paymentId, "PAID", 0);
        send(post("/api/orders/" + orderId + "/payments"), buyer, "{\"paymentId\":\"%s\"}".formatted(paymentId), 200);

        send(post("/api/admin/reconciliation/run"), buyer, "", 403);
        run(admin);
        assertEquals(0, open(orderId));

        pg(paymentId, "CANCELLED", 1000); // PortOne 콘솔에서 직접 취소
        run(admin);
        run(admin); // 두 번 돌려도 한 건
        assertEquals(1, open(orderId));

        pg(paymentId, "PAID", 0); // 다시 일치하면 저절로 닫힌다
        run(admin);
        assertEquals(0, open(orderId));
        pg(paymentId, "CANCELLED", 1000);
        run(admin);
        assertEquals(1, open(orderId));

        jdbc.update("UPDATE payment SET paid_at = '2016-05-05 12:00+09' WHERE order_id = ?", orderId);
        send(post("/api/admin/settlements?date=2016-05-05"), admin, "", 200);
        long settlement = jdbc.queryForObject("SELECT id FROM settlement WHERE settle_date = '2016-05-05'", Long.class);
        String approve = "/api/admin/settlements/" + settlement + "/approve";
        send(post(approve), admin, "", 409);

        long mismatch = jdbc.queryForObject("SELECT m.id FROM pg_mismatch m JOIN payment p ON p.id = m.payment_id "
                + "WHERE p.order_id = ? AND m.resolved_at IS NULL", Long.class, orderId);
        String resolve = "/api/admin/reconciliation/" + mismatch + "/resolve";
        send(post(resolve), admin, "{\"memo\":\" \"}", 400);
        send(post(resolve), admin, "{\"memo\":\"확인함\"}", 204);
        send(post(resolve), admin, "{\"memo\":\"확인함\"}", 409);
        run(admin); // 확인한 건은 같은 금액이면 다시 올라오지 않는다
        assertEquals(0, open(orderId));
        send(get("/api/admin/reconciliation"), admin, "", 200);
        send(post(approve), admin, "", 204);

        jdbc.update("DELETE FROM settlement_item WHERE settlement_id = ?", settlement); // 다른 정산 테스트에 남기지 않는다
        jdbc.update("DELETE FROM settlement WHERE id = ?", settlement);
    }

    @Test
    void full_console_cancel_is_reflected_but_partial_is_not() throws Exception {
        doThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY)).when(portOne).get(anyString());
        String seller = login("SELLER");
        String buyer = login("BUYER");
        String admin = login("ADMIN");
        long product = send(post("/api/products"), seller, "{\"name\":\"p\",\"price\":1000,\"stock\":5,\"flashSale\":false}", 201)
                .get("id").asLong();
        long orderId = send(post("/api/orders"), buyer, "{\"items\":[{\"productId\":%d,\"quantity\":2}]}".formatted(product), 201)
                .get("id").asLong();
        String paymentId = "order-" + orderId + "-reflect";
        doReturn(new PortOnePayment("PAID", new PortOnePayment.Amount(2000, 0), "KRW")).when(portOne).get(paymentId);
        send(post("/api/orders/" + orderId + "/payments"), buyer, "{\"paymentId\":\"%s\"}".formatted(paymentId), 200);

        doReturn(new PortOnePayment("PARTIAL_CANCELLED", new PortOnePayment.Amount(2000, 500), "KRW")).when(portOne).get(paymentId);
        run(admin);
        long mismatch = jdbc.queryForObject("SELECT m.id FROM pg_mismatch m JOIN payment p ON p.id = m.payment_id "
                + "WHERE p.order_id = ? AND m.resolved_at IS NULL", Long.class, orderId);
        String reflect = "/api/admin/reconciliation/" + mismatch + "/reflect";
        send(post(reflect), buyer, "", 403);
        send(post(reflect), admin, "", 409); // 일부 취소는 반영하지 않는다

        doReturn(new PortOnePayment("CANCELLED", new PortOnePayment.Amount(2000, 2000), "KRW")).when(portOne).get(paymentId);
        run(admin);
        assertEquals(3, jdbc.queryForObject("SELECT stock FROM inventory WHERE product_id = ?", Integer.class, product));
        send(post(reflect), admin, "", 204);
        assertEquals("REFUNDED", jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId));
        assertEquals("CANCELED", jdbc.queryForObject("SELECT status FROM payment WHERE order_id = ?", String.class, orderId));
        assertEquals(5, jdbc.queryForObject("SELECT stock FROM inventory WHERE product_id = ?", Integer.class, product)); // 발송 전이라 되돌린다
        assertEquals(2000, jdbc.queryForObject("SELECT sum(r.amount) FROM refund r JOIN payment p ON p.id = r.payment_id "
                + "WHERE p.order_id = ? AND r.status = 'COMPLETED'", Long.class, orderId));
        assertEquals(0, open(orderId));
        send(post(reflect), admin, "", 404);
    }

    private void pg(String paymentId, String state, long cancelled) {
        doReturn(new PortOnePayment(state, new PortOnePayment.Amount(1000, cancelled), "KRW")).when(portOne).get(paymentId);
    }

    private void run(String admin) throws Exception {
        send(post("/api/admin/reconciliation/run"), admin, "", 200);
    }

    private int open(long orderId) {
        return jdbc.queryForObject("SELECT count(*) FROM pg_mismatch m JOIN payment p ON p.id = m.payment_id "
                + "WHERE p.order_id = ? AND m.resolved_at IS NULL", Integer.class, orderId);
    }
}
