package com.sihwan.market.benefit;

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

/** 쿠폰과 적립금: 할인, 적립, 취소·환불 때의 복구. */
@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class BenefitTest {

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

    @Autowired org.springframework.security.crypto.password.PasswordEncoder encoder;

    private String admin() throws Exception {
        String email = UUID.randomUUID() + "@test.com";
        jdbc.update("INSERT INTO member (email, password_hash, name, role) VALUES (?, ?, 'a', 'ADMIN')",
                email, encoder.encode("password123"));
        String res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(res).get("accessToken").asString();
    }

    // 토큰의 sub가 회원 id다
    private long memberId(String token) throws Exception {
        String payload = token.substring("Bearer ".length()).split("[.]")[1];
        return Long.parseLong(json.readTree(java.util.Base64.getUrlDecoder().decode(payload)).get("sub").asString());
    }

    private long points(String buyer) throws Exception {
        return send(get("/api/me/points"), buyer, "", 200).get("balance").asLong();
    }

    private String newCoupon(String admin, int maxIssue) throws Exception {
        String code = "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        send(post("/api/admin/coupons"), admin, ("{\"code\":\"%s\",\"name\":\"신규\",\"discountType\":\"FIXED\",\"value\":1000,"
                + "\"maxDiscount\":0,\"minOrderAmount\":5000,\"expiresOn\":\"2099-12-31\",\"maxIssue\":%d}").formatted(code, maxIssue), 201);
        return code;
    }

    private long coupon(String buyer, String admin, int maxIssue) throws Exception {
        send(post("/api/me/coupons"), buyer, "{\"code\":\"%s\"}".formatted(newCoupon(admin, maxIssue).toLowerCase()), 204);
        return send(get("/api/me/coupons"), buyer, "", 200).get(0).get("id").asLong();
    }

    private static String order(long product, long couponId, long usePoints) {
        return "{\"items\":[{\"productId\":%d,\"quantity\":1}],\"memberCouponId\":%s,\"usePoints\":%d,"
                .formatted(product, couponId == 0 ? "null" : couponId, usePoints)
                + "\"shipping\":{\"recipient\":\"a\",\"phone\":\"010-0000-0000\",\"address\":\"b\"}}";
    }

    @Test
    void coupon_and_points_discount_earn_and_come_back() throws Exception {
        String admin = admin();
        String seller = login("SELLER");
        String buyer = login("BUYER");
        send(put("/api/seller/shipping-policy"), seller, "{\"shippingFee\":3000,\"freeShippingOver\":0}", 204);
        long product = send(post("/api/products"), seller,
                "{\"name\":\"컵\",\"price\":10000,\"stock\":10,\"flashSale\":false}", 201).get("id").asLong();

        // 쿠폰 등록: 한 번만, 수량 한정, 없는 코드
        String code = newCoupon(admin, 1);
        send(post("/api/admin/coupons"), admin, "{\"code\":\"%s\",\"name\":\"x\",\"discountType\":\"FIXED\",\"value\":1,\"maxDiscount\":0,\"minOrderAmount\":0,\"maxIssue\":0,\"expiresOn\":\"2099-12-31\"}".formatted(code), 409);
        send(post("/api/admin/coupons"), buyer, "{}", 403);
        send(post("/api/me/coupons"), buyer, "{\"code\":\"NOSUCHCODE\"}", 404);
        send(post("/api/me/coupons"), buyer, "{\"code\":\"%s\"}".formatted(code), 204);
        send(post("/api/me/coupons"), buyer, "{\"code\":\"%s\"}".formatted(code), 409);
        send(post("/api/me/coupons"), login("BUYER"), "{\"code\":\"%s\"}".formatted(code), 409);
        long couponId = send(get("/api/me/coupons"), buyer, "", 200).get(0).get("id").asLong();

        jdbc.update("UPDATE member SET points = 500 WHERE id = ?", memberId(buyer));
        String quote = "{\"items\":[{\"productId\":%d,\"quantity\":1}],\"memberCouponId\":%d,\"usePoints\":%d}";
        JsonNode q = send(post("/api/orders/quote"), buyer, quote.formatted(product, couponId, 500), 200);
        assertEquals(1000, q.get("couponDiscount").asLong());
        assertEquals(500, q.get("pointsUsed").asLong());
        assertEquals(11500, q.get("total").asLong()); // 10,000 - 1,000 - 500 + 배송비 3,000
        send(post("/api/orders/quote"), buyer, quote.formatted(product, couponId, 99999), 400);
        send(post("/api/orders/quote"), buyer, quote.formatted(product, couponId + 999, 0), 400);

        // 주문 → 결제 금액은 할인 뒤 금액
        long orderId = send(post("/api/orders"), buyer, order(product, couponId, 500), 201).get("id").asLong();
        assertEquals(0, points(buyer));
        send(post("/api/orders/quote"), buyer, quote.formatted(product, couponId, 0), 400); // 쿠폰은 이미 씀
        String paymentId = "order-" + orderId + "-ben";
        when(portOne.get(paymentId)).thenReturn(new PortOnePayment("PAID", new PortOnePayment.Amount(11500, 0), "KRW"));
        send(post("/api/orders/" + orderId + "/payments"), buyer, "{\"paymentId\":\"%s\"}".formatted(paymentId), 200);
        long itemId = send(get("/api/orders/" + orderId), buyer, "", 200).get("items").get(0).get("id").asLong();
        send(post("/api/seller/orders/items/" + itemId + "/ship"), seller, "{}", 204);

        // 수령확인: 낸 금액 8,500원의 1% 적립, 두 번 적립되지 않음
        send(post("/api/orders/" + orderId + "/items/" + itemId + "/receive"), buyer, "", 204);
        assertEquals(85, points(buyer));
        send(post("/api/orders/" + orderId + "/items/" + itemId + "/receive"), buyer, "", 409);
        assertEquals(85, points(buyer));

        // 불량 반품: 현금은 낸 만큼(8,500 + 배송비 3,000), 쓴 적립금은 돌려받고 적립분은 회수
        send(post("/api/orders/" + orderId + "/items/" + itemId + "/return"), buyer,
                "{\"type\":\"RETURN\",\"reason\":\"DEFECT\",\"detail\":\"x\"}", 201);
        send(post("/api/seller/returns/" + send(get("/api/seller/returns"), seller, "", 200).get(0).get("id").asLong() + "/complete"),
                seller, "{}", 204);
        verify(portOne).cancel(eq(paymentId), eq(11500L), anyString());
        assertEquals(500, points(buyer));
        assertEquals(1500L, jdbc.queryForObject("SELECT discount FROM refund WHERE order_item_id = ?", Long.class, itemId));

        // 결제 전 취소: 쿠폰과 적립금이 돌아온다
        long second = coupon(buyer, admin, 0);
        long again = send(post("/api/orders"), buyer, order(product, second, 400), 201).get("id").asLong();
        assertEquals(100, points(buyer));
        send(post("/api/orders/" + again + "/cancel"), buyer, "", 204);
        assertEquals(500, points(buyer));
        send(post("/api/orders/quote"), buyer, quote.formatted(product, second, 0), 200);
    }
}
