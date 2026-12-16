package com.sihwan.market.refund;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sihwan.market.payment.PortOneClient;
import com.sihwan.market.payment.PortOnePayment;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 발송 뒤 반품과 교환. */
@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class ReturnTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean PortOneClient portOne;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    private JsonNode send(MockHttpServletRequestBuilder request, String token, String body, int expected) throws Exception {
        String res = mvc.perform(request.header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
        return res.isEmpty() ? null : json.readTree(res);
    }

    private String login(String role) throws Exception {
        String email = UUID.randomUUID() + "@test.com";
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(
                "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"%s\",\"storeName\":\"가게\"}"
                        .formatted(email, role))).andExpect(status().isCreated());
        String res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(res).get("accessToken").asString();
    }

    private record Bought(long product, long orderId, long itemId, String paymentId) {}

    /** 10,000원 2개를 사고(배송비 3,000원) 발송까지 한다. */
    private Bought buyAndShip(String seller, String buyer, long product) throws Exception {
        long orderId = send(post("/api/orders"), buyer,
                "{\"items\":[{\"productId\":%d,\"quantity\":2}],\"shipping\":{\"recipient\":\"a\",\"phone\":\"010-0000-0000\",\"address\":\"b\"}}"
                        .formatted(product), 201).get("id").asLong();
        String paymentId = "order-" + orderId + "-ret";
        when(portOne.get(paymentId)).thenReturn(new PortOnePayment("PAID", new PortOnePayment.Amount(23000, 0), "KRW"));
        send(post("/api/orders/" + orderId + "/payments"), buyer, "{\"paymentId\":\"%s\"}".formatted(paymentId), 200);
        long itemId = item(buyer, orderId).get("id").asLong();
        send(post("/api/seller/orders/items/" + itemId + "/ship"), seller, "{}", 204);
        return new Bought(product, orderId, itemId, paymentId);
    }

    private JsonNode item(String buyer, long orderId) throws Exception {
        return send(get("/api/orders/" + orderId), buyer, "", 200).get("items").get(0);
    }

    // 상품 상세는 캐시되므로 DB를 직접 본다
    private int stock(long product) {
        return jdbc.queryForObject("SELECT stock FROM inventory WHERE product_id = ?", Integer.class, product);
    }

    private static String body(String type, String reason) {
        return "{\"type\":\"%s\",\"reason\":\"%s\",\"detail\":\"설명\"}".formatted(type, reason);
    }

    private long latestReturn(String seller) throws Exception {
        return send(get("/api/seller/returns"), seller, "", 200).get(0).get("id").asLong();
    }

    @Test
    void return_refunds_after_seller_receives_and_exchange_ships_again() throws Exception {
        String seller = login("SELLER");
        String buyer = login("BUYER");
        send(put("/api/seller/shipping-policy"), seller, "{\"shippingFee\":3000,\"freeShippingOver\":0}", 204);
        long product = send(post("/api/products"), seller,
                "{\"name\":\"컵\",\"price\":10000,\"stock\":10,\"flashSale\":false}", 201).get("id").asLong();

        // 단순변심 반품: 거절 → 취소 → 다시 신청 → 회수 확인
        Bought a = buyAndShip(seller, buyer, product);
        String url = "/api/orders/" + a.orderId() + "/items/" + a.itemId() + "/return";
        send(post("/api/orders/" + a.orderId() + "/refunds"), buyer, "{\"orderItemId\":%d}".formatted(a.itemId()), 409);
        send(post(url), login("BUYER"), body("RETURN", "CHANGE_OF_MIND"), 404);
        send(post(url), buyer, body("EXCHANGE", "CHANGE_OF_MIND"), 400);
        send(post(url), buyer, body("RETURN", "CHANGE_OF_MIND"), 201);
        send(post(url), buyer, body("RETURN", "DEFECT"), 409);
        long first = latestReturn(seller);
        send(post("/api/seller/returns/" + first + "/complete"), login("SELLER"), "{}", 404);
        send(post("/api/seller/returns/" + first + "/reject"), seller, "{\"reply\":\"사용 흔적\"}", 204);
        assertEquals("REJECTED", item(buyer, a.orderId()).get("returnStatus").asString());
        send(post("/api/seller/returns/" + first + "/complete"), seller, "{}", 409);
        send(post(url), buyer, body("RETURN", "CHANGE_OF_MIND"), 201);
        send(delete(url), buyer, "", 204);
        send(post(url), buyer, body("RETURN", "CHANGE_OF_MIND"), 201);
        assertEquals(8, stock(product));
        send(post("/api/seller/returns/" + latestReturn(seller) + "/complete"), seller, "{}", 204);
        // 상품 20,000 + 보낼 때 배송비 3,000 - 반품 배송비 3,000
        verify(portOne).cancel(eq(a.paymentId()), eq(20000L), anyString());
        assertEquals(10, stock(product));
        assertEquals("COMPLETED", item(buyer, a.orderId()).get("returnStatus").asString());

        // 불량 교환: 새 상품이 나가고, 다시 수령확인한다
        Bought b = buyAndShip(seller, buyer, product);
        String exchange = "/api/orders/" + b.orderId() + "/items/" + b.itemId() + "/return";
        send(post(exchange), buyer, body("EXCHANGE", "DEFECT"), 201);
        send(post("/api/seller/returns/" + latestReturn(seller) + "/complete"), seller, "{\"trackingNo\":\"NEW1\"}", 204);
        assertEquals(6, stock(product));
        assertEquals("NEW1", item(buyer, b.orderId()).get("trackingNo").asString());
        send(post("/api/orders/" + b.orderId() + "/items/" + b.itemId() + "/receive"), buyer, "", 204);

        // 불량 반품: 전액 환불, 재고는 돌려놓지 않는다
        send(post(exchange), buyer, body("RETURN", "DEFECT"), 201);
        send(post("/api/seller/returns/" + latestReturn(seller) + "/complete"), seller, "{}", 204);
        verify(portOne).cancel(eq(b.paymentId()), eq(23000L), anyString());
        assertEquals(6, stock(product));
    }

    @Test
    void admin_handles_returns_only_while_the_seller_is_suspended() throws Exception {
        String seller = login("SELLER");
        String buyer = login("BUYER");
        String admin = admin();
        send(put("/api/seller/shipping-policy"), seller, "{\"shippingFee\":3000,\"freeShippingOver\":0}", 204);
        long product = send(post("/api/products"), seller,
                "{\"name\":\"컵\",\"price\":10000,\"stock\":10,\"flashSale\":false}", 201).get("id").asLong();
        Bought a = buyAndShip(seller, buyer, product);
        send(post("/api/orders/" + a.orderId() + "/items/" + a.itemId() + "/return"), buyer, body("EXCHANGE", "DEFECT"), 201);
        long id = latestReturn(seller);

        send(post("/api/admin/returns/" + id + "/refund"), admin, "", 404);
        jdbc.update("UPDATE member SET suspended_at = now() WHERE id = (SELECT s.member_id FROM seller s "
                + "JOIN product p ON p.seller_id = s.id WHERE p.id = ?)", product);
        send(get("/api/admin/returns"), buyer, "", 403);
        JsonNode rows = send(get("/api/admin/returns?size=100"), admin, "", 200);
        assertEquals(true, rows.toString().contains("\"id\":" + id + ","));

        send(post("/api/admin/returns/" + id + "/refund"), admin, "", 204);
        verify(portOne).cancel(eq(a.paymentId()), eq(23000L), anyString()); // 교환은 환불로 끝난다
        assertEquals("COMPLETED", item(buyer, a.orderId()).get("returnStatus").asString());
        send(post("/api/admin/returns/" + id + "/reject"), admin, "{\"reply\":\"x\"}", 409);
    }

    private String admin() throws Exception {
        String email = UUID.randomUUID() + "@test.com";
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(
                "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"BUYER\"}".formatted(email)))
                .andExpect(status().isCreated());
        jdbc.update("UPDATE member SET role = 'ADMIN' WHERE email = ?", email);
        String res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(res).get("accessToken").asString();
    }
}
