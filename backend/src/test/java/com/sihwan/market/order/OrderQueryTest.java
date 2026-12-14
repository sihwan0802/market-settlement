package com.sihwan.market.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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

@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class OrderQueryTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    private String signupAndLogin(String role) throws Exception {
        String email = UUID.randomUUID() + "@test.com";
        String store = "SELLER".equals(role) ? "\"가게\"" : "null";
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(
                "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"%s\",\"storeName\":%s}"
                        .formatted(email, role, store)));
        String res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(res).get("accessToken").asString();
    }

    private long createProduct(String seller, String name) throws Exception {
        String res = mvc.perform(post("/api/products").header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"%s\",\"price\":1000,\"stock\":50,\"flashSale\":false}".formatted(name)))
                .andReturn().getResponse().getContentAsString();
        return json.readTree(res).get("id").asLong();
    }

    private long order(String buyer, long productId, int qty) throws Exception {
        String res = mvc.perform(post("/api/orders").header("Authorization", buyer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"productId\":%d,\"quantity\":%d}]}".formatted(productId, qty)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(res).get("id").asLong();
    }

    @Test
    void buyer_sees_own_orders_newest_first_with_items() throws Exception {
        String seller = signupAndLogin("SELLER");
        long p = createProduct(seller, "청바지");
        String buyer = signupAndLogin("BUYER");
        String other = signupAndLogin("BUYER");
        long first = order(buyer, p, 1);
        long second = order(buyer, p, 2);

        mvc.perform(get("/api/orders").header("Authorization", buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(second))
                .andExpect(jsonPath("$[0].items[0].productName").value("청바지"))
                .andExpect(jsonPath("$[0].items[0].quantity").value(2))
                .andExpect(jsonPath("$[1].id").value(first));
        // 같은 시각에 만든 주문이어도 (시각, id) 커서로 빠지거나 겹치지 않는다
        jdbc.update("UPDATE orders SET ordered_at = (SELECT ordered_at FROM orders WHERE id = ?) WHERE id = ?", second, first);
        var page1 = json.readTree(mvc.perform(get("/api/orders?size=1").header("Authorization", buyer))
                .andReturn().getResponse().getContentAsString()).get(0);
        assertEquals(second, page1.get("id").asLong());
        mvc.perform(get("/api/orders?size=1").param("beforeAt", page1.get("orderedAt").asString())
                        .param("beforeId", String.valueOf(second)).header("Authorization", buyer))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(first));
        mvc.perform(get("/api/orders?size=1&beforeId=" + first).header("Authorization", buyer))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/orders/" + first).header("Authorization", buyer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalAmount").value(1000));
        // 남의 주문은 없는 것처럼 404
        mvc.perform(get("/api/orders/" + first).header("Authorization", other)).andExpect(status().isNotFound());
        mvc.perform(get("/api/orders").header("Authorization", other)).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void order_keeps_the_product_name_at_order_time() throws Exception {
        String seller = signupAndLogin("SELLER");
        long p = createProduct(seller, "청바지");
        String buyer = signupAndLogin("BUYER");
        long id = order(buyer, p, 1);
        jdbc.update("UPDATE product SET name = '바뀐 이름' WHERE id = ?", p);

        mvc.perform(get("/api/orders/" + id).header("Authorization", buyer))
                .andExpect(jsonPath("$.items[0].productName").value("청바지"));
    }

    @Test
    void seller_sees_only_paid_lines_of_own_products() throws Exception {
        String seller = signupAndLogin("SELLER");
        String otherSeller = signupAndLogin("SELLER");
        long mine = createProduct(seller, "내 상품");
        long theirs = createProduct(otherSeller, "남의 상품");
        String buyer = signupAndLogin("BUYER");
        long paid = order(buyer, mine, 3);
        order(buyer, mine, 1); // 결제 전(CREATED)이라 안 보인다
        order(buyer, theirs, 1);
        jdbc.update("UPDATE orders SET status = 'PAID' WHERE id = ?", paid);

        mvc.perform(get("/api/seller/orders").header("Authorization", seller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].orderId").value(paid))
                .andExpect(jsonPath("$[0].productName").value("내 상품"))
                .andExpect(jsonPath("$[0].amount").value(3000));
    }

    @Test
    void seller_lines_filter_by_delivery_and_period() throws Exception {
        String seller = signupAndLogin("SELLER");
        long p = createProduct(seller, "필터 상품");
        String buyer = signupAndLogin("BUYER");
        long ready = order(buyer, p, 1);
        long shipped = order(buyer, p, 1);
        long old = order(buyer, p, 1);
        jdbc.update("UPDATE orders SET status = 'PAID', recipient = '홍' WHERE id IN (?, ?, ?)", ready, shipped, old);
        jdbc.update("UPDATE order_item SET delivery_status = 'SHIPPED' WHERE order_id = ?", shipped);
        jdbc.update("UPDATE orders SET ordered_at = '2020-03-15T12:00:00+09:00' WHERE id = ?", old);
        String auth = seller;

        mvc.perform(get("/api/seller/orders?delivery=SHIPPED").header("Authorization", auth))
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].orderId").value(shipped));
        mvc.perform(get("/api/seller/orders?delivery=READY").header("Authorization", auth))
                .andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/seller/orders?from=2020-03-15&to=2020-03-15").header("Authorization", auth))
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].orderId").value(old));
        mvc.perform(get("/api/seller/orders?from=2020-03-16").header("Authorization", auth))
                .andExpect(jsonPath("$.length()").value(2));
        // 환불이 걸린 항목은 발송 대기에서 빠진다
        long pay = jdbc.queryForObject("INSERT INTO payment (order_id, idempotency_key, amount, status) VALUES (?, ?, 1000, 'PAID') RETURNING id",
                Long.class, ready, UUID.randomUUID().toString());
        jdbc.update("INSERT INTO refund (payment_id, order_item_id, amount, quantity, status) "
                + "SELECT ?, id, 1000, quantity, 'REQUESTED' FROM order_item WHERE order_id = ?", pay, ready);
        mvc.perform(get("/api/seller/orders?delivery=READY").header("Authorization", auth))
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].orderId").value(old));
        mvc.perform(get("/api/seller/orders?delivery=ABC").header("Authorization", auth)).andExpect(status().isBadRequest());
    }

    @Test
    void roles_are_enforced() throws Exception {
        String seller = signupAndLogin("SELLER");
        String buyer = signupAndLogin("BUYER");
        mvc.perform(get("/api/orders").header("Authorization", seller)).andExpect(status().isForbidden());
        mvc.perform(get("/api/seller/orders").header("Authorization", buyer)).andExpect(status().isForbidden());
        mvc.perform(get("/api/seller/orders")).andExpect(status().isUnauthorized());
    }
}
