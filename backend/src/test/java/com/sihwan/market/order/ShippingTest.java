package com.sihwan.market.order;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

/** 주문 취소, 발송, 수령확인과 그에 따른 환불·탈퇴 제한. */
@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class ShippingTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean PortOneClient portOne;
    @Autowired AutoReceiveService autoReceive;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    private ResultActions send(String token, String url, String body) throws Exception {
        return mvc.perform(post(url).header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(body));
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

    private long order(String seller, String buyer) throws Exception {
        String product = send(seller, "/api/products", "{\"name\":\"p\",\"price\":1000,\"stock\":5,\"flashSale\":false}")
                .andReturn().getResponse().getContentAsString();
        String res = send(buyer, "/api/orders", ("{\"items\":[{\"productId\":%d,\"quantity\":1}],"
                + "\"shipping\":{\"recipient\":\"받는이\",\"phone\":\"010-0000-0000\",\"address\":\"시험로 1\"}}")
                .formatted(json.readTree(product).get("id").asLong()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(res).get("id").asLong();
    }

    private long itemId(String buyer, long orderId) throws Exception {
        String res = mvc.perform(get("/api/orders/" + orderId).header("Authorization", buyer))
                .andReturn().getResponse().getContentAsString();
        return json.readTree(res).get("items").get(0).get("id").asLong();
    }

    @Test
    void shipped_item_is_received_automatically_after_seven_days() throws Exception {
        String seller = login("SELLER");
        String buyer = login("BUYER");
        long orderId = order(seller, buyer);
        long item = itemId(buyer, orderId);
        String paymentId = "order-" + orderId + "-auto";
        when(portOne.get(paymentId)).thenReturn(new PortOnePayment("PAID", new PortOnePayment.Amount(1000), "KRW"));
        send(buyer, "/api/orders/" + orderId + "/payments", "{\"paymentId\":\"%s\"}".formatted(paymentId))
                .andExpect(status().isOk());
        send(seller, "/api/seller/orders/items/" + item + "/ship", "{}").andExpect(status().isNoContent());

        autoReceive.receiveOverdue();
        assertDelivery(buyer, orderId, "SHIPPED"); // 아직 7일 전

        jdbc.update("UPDATE order_item SET shipped_at = now() - interval '8 days' WHERE id = ?", item);
        send(buyer, "/api/orders/" + orderId + "/items/" + item + "/return",
                "{\"type\":\"RETURN\",\"reason\":\"DEFECT\",\"detail\":\"d\"}").andExpect(status().isCreated());
        autoReceive.receiveOverdue();
        assertDelivery(buyer, orderId, "SHIPPED"); // 반품 신청 중

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/api/orders/" + orderId + "/items/" + item + "/return").header("Authorization", buyer))
                .andExpect(status().isNoContent());
        autoReceive.receiveOverdue();
        assertDelivery(buyer, orderId, "DELIVERED");
        org.junit.jupiter.api.Assertions.assertEquals(10L,
                jdbc.queryForObject("SELECT points_earned FROM order_item WHERE id = ?", Long.class, item));
    }

    private void assertDelivery(String buyer, long orderId, String expected) throws Exception {
        mvc.perform(get("/api/orders/" + orderId).header("Authorization", buyer))
                .andExpect(jsonPath("$.items[0].deliveryStatus").value(expected));
    }

    @Test
    void address_can_be_changed_until_the_order_ships() throws Exception {
        String seller = login("SELLER");
        String buyer = login("BUYER");
        long orderId = order(seller, buyer);
        long item = itemId(buyer, orderId);
        String body = "{\"recipient\":\"새 사람\",\"phone\":\"010-1111-2222\",\"address\":\"새 주소\"}";

        change(login("BUYER"), orderId, body).andExpect(status().isNotFound());
        change(buyer, orderId, "{\"recipient\":\"a\",\"phone\":\"x\",\"address\":\"b\"}").andExpect(status().isBadRequest());

        String paymentId = "order-" + orderId + "-address";
        when(portOne.get(paymentId)).thenReturn(new PortOnePayment("PAID", new PortOnePayment.Amount(1000), "KRW"));
        send(buyer, "/api/orders/" + orderId + "/payments", "{\"paymentId\":\"%s\"}".formatted(paymentId))
                .andExpect(status().isOk());
        change(buyer, orderId, body).andExpect(status().isNoContent());
        mvc.perform(get("/api/seller/orders").header("Authorization", seller))
                .andExpect(jsonPath("$[0].address").value("새 주소"));

        send(seller, "/api/seller/orders/items/" + item + "/ship", "{}").andExpect(status().isNoContent());
        change(buyer, orderId, body).andExpect(status().isConflict());
    }

    private ResultActions change(String token, long orderId, String body) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/orders/" + orderId + "/shipping").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void unpaid_order_can_be_canceled_once_by_its_owner() throws Exception {
        String seller = login("SELLER");
        String buyer = login("BUYER");
        long orderId = order(seller, buyer);

        send(login("BUYER"), "/api/orders/" + orderId + "/cancel", "").andExpect(status().isNotFound());
        send(buyer, "/api/orders/" + orderId + "/cancel", "").andExpect(status().isNoContent());
        send(buyer, "/api/orders/" + orderId + "/cancel", "").andExpect(status().isConflict());
        mvc.perform(get("/api/orders/" + orderId).header("Authorization", buyer))
                .andExpect(jsonPath("$.status").value("CANCELED"));
        mvc.perform(get("/api/orders").header("Authorization", buyer))
                .andExpect(jsonPath("$.length()").value(0)); // 취소된 주문은 목록에 없다
    }

    @Test
    void seller_refunds_unshipped_item_without_restocking() throws Exception {
        String seller = login("SELLER");
        String buyer = login("BUYER");
        long orderId = order(seller, buyer);
        long item = itemId(buyer, orderId);
        String refund = "/api/seller/orders/items/" + item + "/refund";
        String body = "{\"reason\":\"품절\"}";

        send(seller, refund, body).andExpect(status().isConflict()); // 결제 전

        String paymentId = "order-" + orderId + "-seller-refund";
        when(portOne.get(paymentId)).thenReturn(new PortOnePayment("PAID", new PortOnePayment.Amount(1000), "KRW"));
        send(buyer, "/api/orders/" + orderId + "/payments", "{\"paymentId\":\"%s\"}".formatted(paymentId))
                .andExpect(status().isOk());
        send(login("SELLER"), refund, body).andExpect(status().isNotFound()); // 남의 가게
        send(seller, refund, "{\"reason\":\" \"}").andExpect(status().isBadRequest());
        send(seller, refund, body).andExpect(status().isNoContent());
        send(seller, refund, body).andExpect(status().isConflict()); // 두 번
        verify(portOne).cancel(paymentId, 1000, "품절");

        String res = mvc.perform(get("/api/orders/" + orderId).header("Authorization", buyer))
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andReturn().getResponse().getContentAsString();
        long productId = json.readTree(res).get("items").get(0).get("productId").asLong();
        mvc.perform(get("/api/products/" + productId)).andExpect(jsonPath("$.stock").value(4)); // 5개 중 1개 주문, 되돌리지 않음
    }

    @Test
    void paid_item_ships_then_cannot_be_refunded_and_is_received() throws Exception {
        String seller = login("SELLER");
        String buyer = login("BUYER");
        long orderId = order(seller, buyer);
        long item = itemId(buyer, orderId);
        String ship = "/api/seller/orders/items/" + item + "/ship";
        String receive = "/api/orders/%d/items/%d/receive".formatted(orderId, item);

        send(seller, ship, "{}").andExpect(status().isConflict()); // 결제 전

        String paymentId = "order-" + orderId + "-ship";
        when(portOne.get(paymentId)).thenReturn(new PortOnePayment("PAID", new PortOnePayment.Amount(1000), "KRW"));
        send(buyer, "/api/orders/" + orderId + "/payments", "{\"paymentId\":\"%s\"}".formatted(paymentId))
                .andExpect(status().isOk());
        send(buyer, "/api/me/withdraw", "{\"password\":\"password123\"}").andExpect(status().isConflict());
        send(buyer, receive, "").andExpect(status().isConflict()); // 발송 전
        send(login("SELLER"), ship, "{}").andExpect(status().isNotFound());
        send(seller, ship, "{\"trackingNo\":\"123-456\"}").andExpect(status().isNoContent());

        mvc.perform(get("/api/seller/orders").header("Authorization", seller))
                .andExpect(jsonPath("$[0].address").value("시험로 1"))
                .andExpect(jsonPath("$[0].deliveryStatus").value("SHIPPED"));
        send(buyer, "/api/orders/" + orderId + "/refunds", "{\"orderItemId\":%d}".formatted(item))
                .andExpect(status().isConflict());
        send(seller, "/api/seller/orders/items/" + item + "/refund", "{\"reason\":\"품절\"}").andExpect(status().isConflict());
        send(buyer, receive, "").andExpect(status().isNoContent());
        mvc.perform(get("/api/orders/" + orderId).header("Authorization", buyer))
                .andExpect(jsonPath("$.items[0].deliveryStatus").value("DELIVERED"))
                .andExpect(jsonPath("$.items[0].trackingNo").value("123-456"));
        send(buyer, "/api/me/withdraw", "{\"password\":\"password123\"}").andExpect(status().isNoContent());
    }
}
