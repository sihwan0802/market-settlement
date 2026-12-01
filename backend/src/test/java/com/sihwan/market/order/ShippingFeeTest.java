package com.sihwan.market.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sihwan.market.payment.PortOneClient;
import com.sihwan.market.payment.PortOnePayment;
import com.sihwan.market.settlement.SettlementService;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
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

/** 배송비: 주문 금액, 마지막 환불에 돌려주기, 수수료 없이 정산. */
@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class ShippingFeeTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired SettlementService settlement;
    @MockitoBean PortOneClient portOne;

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

    private long product(String seller, int price) throws Exception {
        return send(post("/api/products"), seller,
                "{\"name\":\"p\",\"price\":%d,\"stock\":50,\"flashSale\":false}".formatted(price), 201).get("id").asLong();
    }

    @Test
    void fee_is_charged_below_threshold_returned_with_the_last_refund_and_settled_without_commission() throws Exception {
        String seller = login("SELLER");
        send(put("/api/seller/shipping-policy"), seller, "{\"shippingFee\":3000,\"freeShippingOver\":50000}", 204);
        long a = product(seller, 10000);
        long b = product(seller, 20000);
        mvc.perform(get("/api/products/" + a + "/shipping")).andExpect(jsonPath("$.shippingFee").value(3000));
        String buyer = login("BUYER");
        String items = "{\"items\":[{\"productId\":%d,\"quantity\":1},{\"productId\":%d,\"quantity\":%d}]}";

        // 기준 이상이면 무료
        assertEquals(0, send(post("/api/orders/quote"), buyer, items.formatted(a, b, 2), 200).get("shippingTotal").asLong());
        assertEquals(33000, send(post("/api/orders/quote"), buyer, items.formatted(a, b, 1), 200).get("total").asLong());
        JsonNode order = send(post("/api/orders"), buyer, items.formatted(a, b, 1), 201);
        long orderId = order.get("id").asLong();
        assertEquals(33000, order.get("totalAmount").asLong());

        String paymentId = "order-" + orderId + "-fee";
        when(portOne.get(paymentId)).thenReturn(new PortOnePayment("PAID", new PortOnePayment.Amount(33000, 0), "KRW"));
        send(post("/api/orders/" + orderId + "/payments"), buyer, "{\"paymentId\":\"%s\"}".formatted(paymentId), 200);
        JsonNode lines = send(get("/api/orders/" + orderId), buyer, "", 200).get("items");
        long first = lines.get(0).get("id").asLong();
        long second = lines.get(1).get("id").asLong();

        String refunds = "/api/orders/" + orderId + "/refunds";
        send(post(refunds), buyer, "{\"orderItemId\":%d}".formatted(first), 200);
        verify(portOne).cancel(eq(paymentId), eq(10000L), any());

        // 상품 하나만 환불한 날: 매출 33,000(배송비 3,000 포함), 환불 10,000, 수수료는 상품 20,000의 10%
        LocalDate day = LocalDate.of(2015, 3, 1);
        backdate(orderId, day);
        settlement.settle(day);
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM settlement WHERE settle_date = ?", day);
        assertEquals(33000L, row.get("gross_sales"));
        assertEquals(10000L, row.get("refund_amount"));
        assertEquals(3000L, row.get("shipping_amount"));
        assertEquals(2000L, row.get("fee_amount"));
        assertEquals(21000L, row.get("net_amount"));
        assertFalse(settlement.findInconsistent().contains(((Number) row.get("id")).longValue()));

        // 마지막 상품을 환불하면 배송비까지 돌려주고, 다음 정산에서 차감한다
        send(post(refunds), buyer, "{\"orderItemId\":%d}".formatted(second), 200);
        verify(portOne).cancel(eq(paymentId), eq(23000L), any());
        LocalDate next = day.plusDays(1);
        jdbc.update("UPDATE refund SET refunded_at = ?::date + time '12:00' WHERE order_item_id = ?", next.toString(), second);
        settlement.settle(next);
        Map<String, Object> back = jdbc.queryForMap("SELECT * FROM settlement WHERE settle_date = ?", next);
        assertEquals(23000L, back.get("refund_amount"));
        assertEquals(-3000L, back.get("shipping_amount"));
        assertEquals(-2000L, back.get("fee_amount"));
        assertEquals(-21000L, back.get("net_amount"));
        assertFalse(settlement.findInconsistent().contains(((Number) back.get("id")).longValue()));
    }

    private void backdate(long orderId, LocalDate day) {
        String noon = day + " 12:00:00+09";
        jdbc.update("UPDATE payment SET paid_at = ?::timestamptz WHERE order_id = ?", noon, orderId);
        jdbc.update("UPDATE refund SET refunded_at = ?::timestamptz WHERE payment_id IN "
                + "(SELECT id FROM payment WHERE order_id = ?)", noon, orderId);
    }
}
