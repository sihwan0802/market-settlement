package com.sihwan.market.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

/** 관리자의 회원 정지와 상품 숨기기. */
@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class AdminModerationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @Test
    void suspended_member_cannot_log_in_and_old_token_stops_working() throws Exception {
        String email = signup("BUYER");
        String token = login(email);
        String admin = admin();
        long id = jdbc.queryForObject("SELECT id FROM member WHERE email = ?", Long.class, email);

        send(post("/api/admin/members/" + id + "/suspend"), token, "{\"reason\":\"x\"}", 403); // 관리자만
        send(post("/api/admin/members/" + id + "/suspend"), admin, "{\"reason\":\"허위 상품\"}", 204);
        send(post("/api/admin/members/" + id + "/suspend"), admin, "{\"reason\":\"허위 상품\"}", 409);
        send(get("/api/me"), token, null, 401); // 이미 발급한 토큰도 막힌다
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email))).andExpect(status().isForbidden());

        send(post("/api/admin/members/" + id + "/unsuspend"), admin, null, 204);
        send(get("/api/me"), login(email), null, 200);
        long adminId = jdbc.queryForObject("SELECT id FROM member WHERE role = 'ADMIN' LIMIT 1", Long.class);
        send(post("/api/admin/members/" + adminId + "/suspend"), admin, "{\"reason\":\"x\"}", 409); // 관리자는 못 막는다
    }

    @Test
    void blocked_product_is_hidden_and_the_seller_cannot_reopen_it() throws Exception {
        String sellerEmail = signup("SELLER");
        String seller = login(sellerEmail);
        String admin = admin();
        long id = json.readTree(mvc.perform(post("/api/products").header("Authorization", "Bearer " + seller)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"가짜\",\"price\":1000,\"stock\":3,\"flashSale\":false}"))
                .andReturn().getResponse().getContentAsString()).get("id").asLong();

        send(post("/api/admin/products/" + id + "/block"), admin, "{\"reason\":\"허위 광고\"}", 204);
        send(post("/api/admin/products/" + id + "/block"), admin, "{\"reason\":\"허위 광고\"}", 409);
        send(get("/api/products/" + id), null, null, 404);

        // 판매자가 판매 중으로 바꿔도 그대로 숨겨져 있다
        send(put("/api/products/" + id), seller,
                "{\"name\":\"가짜\",\"price\":1000,\"stock\":3,\"status\":\"ON_SALE\"}", 200);
        send(get("/api/products/" + id), null, null, 404);
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM notification n JOIN member m ON m.id = n.member_id "
                + "WHERE m.email = ? AND n.message LIKE '%숨겨졌습니다%'", Integer.class, sellerEmail));

        send(post("/api/admin/products/" + id + "/unblock"), admin, null, 204);
        send(get("/api/products/" + id), null, null, 200);

        // 판매자가 삭제한 상품은 숨김을 풀어도 되살아나지 않는다
        send(delete("/api/products/" + id), seller, null, 204);
        send(post("/api/admin/products/" + id + "/block"), admin, "{\"reason\":\"허위 광고\"}", 204);
        send(post("/api/admin/products/" + id + "/unblock"), admin, null, 204);
        send(get("/api/products/" + id), null, null, 404);
    }

    @Test
    void seller_still_sees_hidden_products_but_not_deleted_ones() throws Exception {
        String seller = login(signup("SELLER"));
        long id = json.readTree(mvc.perform(post("/api/products").header("Authorization", "Bearer " + seller)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"숨김\",\"price\":1000,\"stock\":3,\"flashSale\":false}"))
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        send(put("/api/products/" + id), seller, "{\"name\":\"숨김\",\"price\":1000,\"stock\":3,\"status\":\"HIDDEN\"}", 200);
        assertEquals(1, mine(seller));

        send(delete("/api/products/" + id), seller, null, 204);
        assertEquals(0, mine(seller));
        send(put("/api/products/" + id), seller, "{\"name\":\"숨김\",\"price\":1000,\"stock\":3,\"status\":\"ON_SALE\"}", 200);
        send(get("/api/products/" + id), null, null, 404);
    }

    private int mine(String seller) throws Exception {
        return json.readTree(mvc.perform(get("/api/seller/products").header("Authorization", "Bearer " + seller))
                .andReturn().getResponse().getContentAsString()).size();
    }

    @Test
    void suspending_a_seller_hides_all_their_products() throws Exception {
        String seller = login(signup("SELLER"));
        String admin = admin();
        long id = json.readTree(mvc.perform(post("/api/products").header("Authorization", "Bearer " + seller)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"가게상품\",\"price\":1000,\"stock\":3,\"flashSale\":false}"))
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        long memberId = jdbc.queryForObject("SELECT member_id FROM seller WHERE id = "
                + jdbc.queryForObject("SELECT seller_id FROM product WHERE id = ?", Long.class, id), Long.class);
        send(get("/api/products/" + id), null, null, 200);

        send(post("/api/admin/members/" + memberId + "/suspend"), admin, "{\"reason\":\"사기\"}", 204);

        send(get("/api/products/" + id), null, null, 404);
    }

    private String signup(String role) throws Exception {
        String email = UUID.randomUUID() + "@test.com";
        send(post("/api/auth/signup"), null, "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"%s\",\"storeName\":\"가게\"}"
                .formatted(email, role), 201);
        return email;
    }

    private String admin() throws Exception {
        String email = signup("BUYER");
        jdbc.update("UPDATE member SET role = 'ADMIN' WHERE email = ?", email);
        return login(email);
    }

    private String login(String email) throws Exception {
        return json.readTree(mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                .andReturn().getResponse().getContentAsString()).get("accessToken").asString();
    }

    private void send(MockHttpServletRequestBuilder request, String token, String body, int expected) throws Exception {
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body == null ? "" : body))
                .andExpect(status().is(expected));
    }
}
