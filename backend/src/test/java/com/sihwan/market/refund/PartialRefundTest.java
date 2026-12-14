package com.sihwan.market.refund;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.sihwan.market.payment.PortOneClient;
import com.sihwan.market.payment.PortOnePayment;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 항목 안의 일부 수량 환불. */
@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class PartialRefundTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean PortOneClient portOne;

    private JsonNode send(MockHttpServletRequestBuilder req, String token, String body, int expected) throws Exception {
        if (token != null) {
            req.header("Authorization", token);
        }
        String res = mvc.perform(req.contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
        return res.isEmpty() ? null : json.readTree(res);
    }

    private String login(String email, String role) throws Exception {
        send(post("/api/auth/signup"), null,
                "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"%s\",\"storeName\":\"가게\"}"
                        .formatted(email, role), 201);
        return "Bearer " + send(post("/api/auth/login"), null,
                "{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email), 200).get("accessToken").asString();
    }

    private JsonNode preview(String buyer, long orderId, String lines) throws Exception {
        return send(post("/api/orders/" + orderId + "/refunds/preview"), buyer, "{\"lines\":[" + lines + "]}", 200);
    }

    @Test
    void units_are_refunded_one_by_one_then_shipping_and_coupon_come_back() throws Exception {
        String seller = login(UUID.randomUUID() + "@test.com", "SELLER");
        String buyerEmail = UUID.randomUUID() + "@test.com";
        String buyer = login(buyerEmail, "BUYER");
        send(put("/api/seller/shipping-policy"), seller, "{\"shippingFee\":3000,\"freeShippingOver\":50000}", 204);
        long product = send(post("/api/products"), seller, "{\"name\":\"p\",\"price\":1000,\"stock\":5,\"flashSale\":false}", 201)
                .get("id").asLong();

        String code = "Q" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        jdbc.update("INSERT INTO coupon (code, name, discount_type, value, max_discount, min_order_amount, expires_at, max_issue) "
                + "VALUES (?, 'q', 'FIXED', 1000, 0, 0, now() + interval '1 day', 0)", code);
        send(post("/api/me/coupons"), buyer, "{\"code\":\"%s\"}".formatted(code), 204);
        long coupon = send(get("/api/me/coupons"), buyer, "", 200).get(0).get("id").asLong();

        long orderId = send(post("/api/orders"), buyer, ("{\"items\":[{\"productId\":%d,\"quantity\":3}],\"memberCouponId\":%d,"
                + "\"shipping\":{\"recipient\":\"받는이\",\"phone\":\"010-0000-0000\",\"address\":\"시험로 1\"}}")
                .formatted(product, coupon), 201).get("id").asLong();
        String paymentId = "order-" + orderId + "-partial";
        // 상품 3000 - 쿠폰 1000 + 배송비 3000
        when(portOne.get(paymentId)).thenReturn(new PortOnePayment("PAID", new PortOnePayment.Amount(5000), "KRW"));
        send(post("/api/orders/" + orderId + "/payments"), buyer, "{\"paymentId\":\"%s\"}".formatted(paymentId), 200);
        long item = send(get("/api/orders/" + orderId), buyer, "", 200).get("items").get(0).get("id").asLong();
        String refunds = "/api/orders/" + orderId + "/refunds";

        send(post(refunds), buyer, "{\"orderItemId\":%d,\"quantity\":0}".formatted(item), 400);
        send(post(refunds), buyer, "{\"orderItemId\":%d,\"quantity\":4}".formatted(item), 409);
        assertEquals(666, preview(buyer, orderId, "{\"orderItemId\":%d,\"quantity\":1}".formatted(item)).get("amount").asLong());
        assertEquals(5000, preview(buyer, orderId, "{\"orderItemId\":%d}".formatted(item)).get("amount").asLong());
        send(post(refunds + "/preview"), login(UUID.randomUUID() + "@test.com", "BUYER"), "{\"lines\":[{\"orderItemId\":%d}]}".formatted(item), 404);
        send(post(refunds), buyer, "{\"orderItemId\":%d,\"quantity\":1}".formatted(item), 200);

        JsonNode view = send(get("/api/orders/" + orderId), buyer, "", 200);
        assertEquals("PARTIAL_REFUNDED", view.get("status").asString());
        assertEquals(false, view.get("items").get(0).get("refunded").asBoolean());
        assertEquals(1, view.get("items").get(0).get("refundedQuantity").asInt());
        assertEquals(3, send(get("/api/products/" + product), null, "", 200).get("stock").asInt()); // 2 + 환불 1

        send(post("/api/seller/orders/items/" + item + "/refund"), seller, "{\"reason\":\"품절\",\"quantity\":1}", 204);
        assertEquals(3, send(get("/api/products/" + product), null, "", 200).get("stock").asInt()); // 판매자 환불은 되돌리지 않음
        JsonNode last = preview(buyer, orderId, "{\"orderItemId\":%d}".formatted(item));
        assertEquals(3667, last.get("amount").asLong());
        assertEquals(3000, last.get("shippingFee").asLong());
        send(post(refunds), buyer, "{\"orderItemId\":%d}".formatted(item), 200); // 남은 1개

        InOrder cancels = Mockito.inOrder(portOne);
        cancels.verify(portOne).cancel(paymentId, 666, "구매자 환불 요청");
        cancels.verify(portOne).cancel(paymentId, 667, "품절");
        cancels.verify(portOne).cancel(paymentId, 3667, "구매자 환불 요청"); // 667 + 배송비 3000
        assertEquals("REFUNDED", send(get("/api/orders/" + orderId), buyer, "", 200).get("status").asString());
        assertEquals(1000, jdbc.queryForObject("SELECT sum(discount) FROM refund WHERE order_item_id = ?", Long.class, item));
        assertEquals(coupon, send(get("/api/me/coupons"), buyer, "", 200).get(0).get("id").asLong()); // 쿠폰 복원
        send(post(refunds), buyer, "{\"orderItemId\":%d}".formatted(item), 409);
    }

    @Test
    void remaining_units_can_still_be_shipped() throws Exception {
        String seller = login(UUID.randomUUID() + "@test.com", "SELLER");
        String buyer = login(UUID.randomUUID() + "@test.com", "BUYER");
        long product = send(post("/api/products"), seller, "{\"name\":\"p\",\"price\":1000,\"stock\":5,\"flashSale\":false}", 201)
                .get("id").asLong();
        send(put("/api/seller/shipping-policy"), seller, "{\"shippingFee\":3000,\"freeShippingOver\":50000}", 204);
        long second = send(post("/api/products"), seller, "{\"name\":\"q\",\"price\":500,\"stock\":5,\"flashSale\":false}", 201)
                .get("id").asLong();
        long orderId = send(post("/api/orders"), buyer, ("{\"items\":[{\"productId\":%d,\"quantity\":2},{\"productId\":%d,\"quantity\":1}],"
                + "\"shipping\":{\"recipient\":\"받는이\",\"phone\":\"010-0000-0000\",\"address\":\"시험로 1\"}}")
                .formatted(product, second), 201).get("id").asLong();
        String paymentId = "order-" + orderId + "-partial-ship";
        when(portOne.get(paymentId)).thenReturn(new PortOnePayment("PAID", new PortOnePayment.Amount(5500), "KRW"));
        send(post("/api/orders/" + orderId + "/payments"), buyer, "{\"paymentId\":\"%s\"}".formatted(paymentId), 200);
        JsonNode items = send(get("/api/orders/" + orderId), buyer, "", 200).get("items");
        long item = items.get(0).get("id").asLong();
        String all = "{\"orderItemId\":%d},{\"orderItemId\":%d}".formatted(item, items.get(1).get("id").asLong());
        assertEquals(5500, preview(buyer, orderId, all).get("amount").asLong());
        assertEquals(3000, preview(buyer, orderId, all).get("shippingFee").asLong());

        send(post("/api/orders/" + orderId + "/refunds"), buyer, "{\"orderItemId\":%d,\"quantity\":1}".formatted(item), 200);
        verify(portOne).cancel(paymentId, 1000, "구매자 환불 요청");
        for (JsonNode line : send(get("/api/seller/orders?delivery=READY"), seller, "", 200)) {
            assertEquals(line.get("itemId").asLong() == item ? 1 : 0, line.get("refundedQuantity").asInt());
        }
        send(post("/api/seller/orders/items/" + item + "/ship"), seller, "{}", 204);
    }

    @Test
    void part_of_a_delivered_item_is_returned_and_points_follow_the_kept_units() throws Exception {
        String seller = login(UUID.randomUUID() + "@test.com", "SELLER");
        String buyer = login(UUID.randomUUID() + "@test.com", "BUYER");
        send(put("/api/seller/shipping-policy"), seller, "{\"shippingFee\":3000,\"freeShippingOver\":0}", 204);
        long product = send(post("/api/products"), seller, "{\"name\":\"p\",\"price\":10000,\"stock\":5,\"flashSale\":false}", 201)
                .get("id").asLong();
        long orderId = send(post("/api/orders"), buyer, ("{\"items\":[{\"productId\":%d,\"quantity\":3}],"
                + "\"shipping\":{\"recipient\":\"받는이\",\"phone\":\"010-0000-0000\",\"address\":\"시험로 1\"}}")
                .formatted(product), 201).get("id").asLong();
        String paymentId = "order-" + orderId + "-partial-return";
        when(portOne.get(paymentId)).thenReturn(new PortOnePayment("PAID", new PortOnePayment.Amount(33000), "KRW"));
        send(post("/api/orders/" + orderId + "/payments"), buyer, "{\"paymentId\":\"%s\"}".formatted(paymentId), 200);
        long item = send(get("/api/orders/" + orderId), buyer, "", 200).get("items").get(0).get("id").asLong();

        // 발송 전에 1개 환불, 남은 2개만 적립
        send(post("/api/orders/" + orderId + "/refunds"), buyer, "{\"orderItemId\":%d,\"quantity\":1}".formatted(item), 200);
        send(post("/api/seller/orders/items/" + item + "/ship"), seller, "{}", 204);
        send(post("/api/orders/" + orderId + "/items/" + item + "/receive"), buyer, "", 204);
        assertEquals(200, points(item));

        String url = "/api/orders/" + orderId + "/items/" + item + "/return";
        String body = "{\"type\":\"RETURN\",\"reason\":\"%s\",\"detail\":\"설명\"%s}";
        send(post(url), buyer, body.formatted("DEFECT", ",\"quantity\":3"), 409);
        send(post(url), buyer, body.formatted("DEFECT", ",\"quantity\":1"), 201);
        complete(seller);
        verify(portOne).cancel(paymentId, 10000, "반품 회수 확인");
        assertEquals(100, points(item));

        // 남은 1개는 단순변심: 가는 배송비를 돌려주고 반품 배송비를 뺀다
        JsonNode expected = send(post("/api/orders/" + orderId + "/refunds/preview"), buyer,
                "{\"lines\":[{\"orderItemId\":%d}],\"chargeReturnFee\":true}".formatted(item), 200);
        assertEquals(10000, expected.get("amount").asLong());
        assertEquals(3000, expected.get("returnFee").asLong());
        send(post(url), buyer, body.formatted("CHANGE_OF_MIND", ""), 201);
        complete(seller);
        verify(portOne, Mockito.times(2)).cancel(paymentId, 10000, "반품 회수 확인");
        assertEquals(0, points(item));
        assertEquals("REFUNDED", send(get("/api/orders/" + orderId), buyer, "", 200).get("status").asString());
    }

    private long points(long item) {
        return jdbc.queryForObject("SELECT points_earned FROM order_item WHERE id = ?", Long.class, item);
    }

    private void complete(String seller) throws Exception {
        long id = send(get("/api/seller/returns"), seller, "", 200).get(0).get("id").asLong();
        send(post("/api/seller/returns/" + id + "/complete"), seller, "{}", 204);
    }
}
