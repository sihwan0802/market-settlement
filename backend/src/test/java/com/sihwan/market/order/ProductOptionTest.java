package com.sihwan.market.order;

import static org.mockito.Mockito.when;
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

/** 옵션별 가격과 재고: 주문, 취소, 환불. */
@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class ProductOptionTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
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

    private int stock(long product, int index) throws Exception {
        return json.readTree(mvc.perform(get("/api/products/" + product + "/options"))
                .andReturn().getResponse().getContentAsString()).get(index).get("stock").asInt();
    }

    private static String item(long product, Long option, int quantity) {
        return "{\"productId\":%d,\"quantity\":%d,\"optionId\":%s}".formatted(product, quantity, option);
    }

    @Test
    void options_have_their_own_price_and_stock_through_order_cancel_and_refund() throws Exception {
        String seller = login("SELLER");
        long product = send(post("/api/products"), seller,
                "{\"name\":\"티\",\"price\":10000,\"stock\":100,\"flashSale\":false}", 201).get("id").asLong();
        String url = "/api/products/" + product + "/options";
        String two = "{\"options\":[{\"name\":\"M\",\"extraPrice\":0,\"stock\":3},{\"name\":\"L\",\"extraPrice\":2000,\"stock\":1}]}";
        send(put(url), login("SELLER"), two, 403);
        send(put(url), seller, two, 204);
        JsonNode list = json.readTree(mvc.perform(get(url)).andReturn().getResponse().getContentAsString());
        long m = list.get(0).get("id").asLong();
        long l = list.get(1).get("id").asLong();
        assertEquals(4, send(get("/api/products/" + product), seller, "", 200).get("stock").asInt());

        String buyer = login("BUYER");
        String orders = "{\"items\":[%s]}";
        send(post("/api/orders"), buyer, orders.formatted(item(product, null, 1)), 400); // 옵션 필수
        send(post("/api/orders"), buyer, orders.formatted(item(product, 999999999L, 1)), 400);
        send(post("/api/orders"), buyer, orders.formatted(item(product, l, 2)), 409); // L 재고 1
        String both = orders.formatted(item(product, l, 1) + "," + item(product, m, 2));
        assertEquals(32000, send(post("/api/orders/quote"), buyer, both, 200).get("total").asLong());

        long canceled = send(post("/api/orders"), buyer, both, 201).get("id").asLong();
        assertEquals(1, stock(product, 0));
        assertEquals(0, stock(product, 1));
        send(post("/api/orders/" + canceled + "/cancel"), buyer, "", 204);
        assertEquals(3, stock(product, 0));
        assertEquals(1, stock(product, 1));

        long paid = send(post("/api/orders"), buyer, orders.formatted(item(product, l, 1)), 201).get("id").asLong();
        String paymentId = "order-" + paid + "-opt";
        when(portOne.get(paymentId)).thenReturn(new PortOnePayment("PAID", new PortOnePayment.Amount(12000, 0), "KRW"));
        send(post("/api/orders/" + paid + "/payments"), buyer, "{\"paymentId\":\"%s\"}".formatted(paymentId), 200);
        JsonNode line = send(get("/api/orders/" + paid), buyer, "", 200).get("items").get(0);
        assertEquals("티 (L)", line.get("productName").asString());
        assertEquals(0, stock(product, 1));
        send(post("/api/orders/" + paid + "/refunds"), buyer, "{\"orderItemId\":%d}".formatted(line.get("id").asLong()), 200);
        assertEquals(1, stock(product, 1));

        // 목록에서 뺀 옵션은 팔지 않는다. 과거 주문의 이름은 남는다
        send(put(url), seller, "{\"options\":[{\"id\":%d,\"name\":\"M\",\"extraPrice\":0,\"stock\":5}]}".formatted(m), 204);
        send(post("/api/orders"), buyer, orders.formatted(item(product, l, 1)), 400);
        assertEquals("티 (L)", send(get("/api/orders/" + paid), buyer, "", 200).get("items").get(0).get("productName").asString());
        send(put("/api/products/" + product), seller,
                "{\"name\":\"티\",\"price\":10000,\"stock\":5,\"status\":\"ON_SALE\"}", 200);
        // 옵션을 모두 없애면 상품 재고로 돌아간다
        send(put(url), seller, "{\"options\":[]}", 204);
        assertEquals(100, send(get("/api/products/" + product), seller, "", 200).get("stock").asInt());
    }
}
