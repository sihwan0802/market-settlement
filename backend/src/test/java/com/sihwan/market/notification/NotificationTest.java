package com.sihwan.market.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sihwan.market.payment.PortOneClient;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 알림함: 이벤트가 알림을 만들고, 본인 것만 읽고, 오래된 읽은 알림은 지워진다. */
@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class NotificationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired NotificationCleanupService cleanup;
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
        return token(email);
    }

    private String token(String email) throws Exception {
        String res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(res).get("accessToken").asString();
    }

    private long memberId(String token) throws Exception {
        String payload = token.substring("Bearer ".length()).split("[.]")[1];
        return Long.parseLong(json.readTree(java.util.Base64.getUrlDecoder().decode(payload)).get("sub").asString());
    }

    private long unread(String token) throws Exception {
        return send(get("/api/me/notifications/unread-count"), token, "", 200).get("count").asLong();
    }

    @Test
    void question_and_answer_notify_the_other_side_and_only_owner_can_read() throws Exception {
        String seller = login("SELLER");
        String buyer = login("BUYER");
        long product = send(post("/api/products"), seller,
                "{\"name\":\"컵\",\"price\":10000,\"stock\":10,\"flashSale\":false}", 201).get("id").asLong();

        send(post("/api/products/%d/questions".formatted(product)), buyer, "{\"content\":\"크기가 어떻게 되나요\"}", 201);
        assertEquals(1, unread(seller));
        assertEquals(0, unread(buyer));

        long questionId = jdbc.queryForObject("SELECT max(id) FROM question WHERE product_id = ?", Long.class, product);
        send(put("/api/seller/questions/%d/answer".formatted(questionId)), seller, "{\"content\":\"10cm 입니다\"}", 204);
        JsonNode mine = send(get("/api/me/notifications"), buyer, "", 200);
        assertEquals(1, mine.size());
        assertEquals("product/" + product, mine.get(0).get("link").asString());
        assertEquals(false, mine.get(0).get("read").asBoolean());

        // 남의 알림은 읽음 처리되지 않는다
        long id = mine.get(0).get("id").asLong();
        send(post("/api/me/notifications/%d/read".formatted(id)), seller, "", 204);
        assertEquals(1, unread(buyer));
        send(post("/api/me/notifications/%d/read".formatted(id)), buyer, "", 204);
        assertEquals(0, unread(buyer));

        send(post("/api/me/notifications/read-all"), seller, "", 204);
        assertEquals(0, unread(seller));
        send(get("/api/me/notifications"), "Bearer bad", "", 401);
    }

    @Test
    void expiring_coupon_is_notified_once_and_old_read_notifications_are_deleted() throws Exception {
        String buyer = login("BUYER");
        long buyerId = memberId(buyer);
        String adminEmail = UUID.randomUUID() + "@test.com";
        jdbc.update("INSERT INTO member (email, password_hash, name, role) VALUES (?, ?, 'a', 'ADMIN')",
                adminEmail, encoder.encode("password123"));
        String admin = token(adminEmail);
        String code = "N" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        send(post("/api/admin/coupons"), admin, ("{\"code\":\"%s\",\"name\":\"곧만료\",\"discountType\":\"FIXED\",\"value\":1000,"
                + "\"maxDiscount\":0,\"minOrderAmount\":0,\"expiresOn\":\"%s\",\"maxIssue\":0}")
                .formatted(code, LocalDate.now().plusDays(1)), 201);
        send(post("/api/me/coupons"), buyer, "{\"code\":\"%s\"}".formatted(code), 204);

        cleanup.daily();
        cleanup.daily(); // 두 번 돌려도 한 번만 알린다
        assertEquals(1, unread(buyer));

        jdbc.update("UPDATE notification SET read_at = now() - interval '31 days' WHERE member_id = ?", buyerId);
        cleanup.daily();
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM notification WHERE member_id = ?", Long.class, buyerId));
    }
}
