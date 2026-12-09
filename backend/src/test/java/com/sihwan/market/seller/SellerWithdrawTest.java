package com.sihwan.market.seller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

/** 판매자 탈퇴: 진행 중인 거래나 확정 전 정산이 있으면 막고, 없으면 상품을 숨기고 연락 정보를 비운다. */
@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class SellerWithdrawTest {

    private static final String BODY = "{\"password\":\"password123\"}";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @Test
    void seller_with_an_unshipped_order_cannot_withdraw() throws Exception {
        String email = signup();
        String token = login(email);
        long product = product(token);
        long buyer = jdbc.queryForObject("SELECT id FROM member WHERE email = ?", Long.class, signup());
        long seller = jdbc.queryForObject("SELECT s.id FROM seller s JOIN member m ON m.id = s.member_id WHERE m.email = ?", Long.class, email);
        long order = jdbc.queryForObject("INSERT INTO orders (buyer_id, status, total_amount) VALUES (?, 'PAID', 1000) RETURNING id", Long.class, buyer);
        long item = jdbc.queryForObject("INSERT INTO order_item (order_id, product_id, seller_id, unit_price, quantity, amount, product_name) "
                + "VALUES (?, ?, ?, 1000, 1, 1000, '컵') RETURNING id", Long.class, order, product, seller);

        withdraw(token, 409);
        jdbc.update("UPDATE order_item SET delivery_status = 'SHIPPED' WHERE id = ?", item);
        withdraw(token, 409);
        // 받은 지 7일이 안 됐으면 반품·교환이 들어올 수 있어 막는다
        jdbc.update("UPDATE order_item SET delivery_status = 'DELIVERED', delivered_at = now() WHERE id = ?", item);
        withdraw(token, 409);
        // 환불이 끝난 항목은 더 이상 막지 않는다 (판매·환불은 정산에 반영돼 있어야 한다)
        jdbc.update("UPDATE order_item SET delivered_at = now() - interval '8 days' WHERE id = ?", item);
        jdbc.queryForObject("INSERT INTO payment (order_id, idempotency_key, amount, status) VALUES (?, ?, 1000, 'PAID') RETURNING id",
                Long.class, order, UUID.randomUUID().toString());
        withdraw(token, 409); // 결제가 정산에 아직 반영되지 않았다
        long settlement = jdbc.queryForObject("INSERT INTO settlement (seller_id, settle_date, gross_sales, refund_amount, fee_rate, fee_amount, net_amount, shipping_amount) "
                + "VALUES (?, current_date, 1000, 0, 0.1, 100, 900, 0) RETURNING id", Long.class, seller);
        jdbc.update("INSERT INTO settlement_item (settlement_id, source_type, source_id, amount) VALUES (?, 'SALE', ?, 1000)", settlement, item);
        withdraw(token, 409); // 정산이 확정 전이다
        jdbc.update("UPDATE settlement SET status = 'APPROVED' WHERE id = ?", settlement);
        withdraw(token, 204);
    }

    @Test
    void withdrawing_seller_hides_the_products_and_clears_contact_but_keeps_the_store() throws Exception {
        String email = signup();
        String token = login(email);
        long product = product(token);

        withdraw(token, 204);
        assertEquals("HIDDEN", jdbc.queryForObject("SELECT status FROM product WHERE id = ?", String.class, product));
        assertEquals("", jdbc.queryForObject("SELECT s.phone FROM seller s WHERE s.id = (SELECT seller_id FROM product WHERE id = ?)", String.class, product));
        assertEquals("가게", jdbc.queryForObject("SELECT s.store_name FROM seller s WHERE s.id = (SELECT seller_id FROM product WHERE id = ?)", String.class, product));
        mvc.perform(get("/api/products/" + product)).andExpect(status().isNotFound());
        mvc.perform(get("/api/me").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized()); // 토큰도 막힌다
    }

    private String signup() throws Exception {
        String email = UUID.randomUUID() + "@test.com";
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(
                "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"SELLER\",\"storeName\":\"가게\",\"phone\":\"010-1111-2222\"}"
                        .formatted(email))).andExpect(status().isCreated());
        jdbc.update("UPDATE seller SET phone = '010-1111-2222', representative = '대표' WHERE member_id = (SELECT id FROM member WHERE email = ?)", email);
        return email;
    }

    private String login(String email) throws Exception {
        return json.readTree(mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                .andReturn().getResponse().getContentAsString()).get("accessToken").asString();
    }

    private long product(String token) throws Exception {
        return json.readTree(mvc.perform(post("/api/products").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"컵\",\"price\":1000,\"stock\":3,\"flashSale\":false}"))
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    private void withdraw(String token, int expected) throws Exception {
        mvc.perform(post("/api/me/withdraw").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().is(expected));
    }
}
