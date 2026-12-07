package com.sihwan.market.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class BuyerListTest {

    private static final String HOME = "{\"recipient\":\"홍길동\",\"phone\":\"010-0000-0000\",\"address\":\"서울\"}";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    private String login(String email, String role) throws Exception {
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"%s\",\"storeName\":\"가게\"}"
                                .formatted(email, role)))
                .andExpect(status().isCreated());
        String res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(res).get("accessToken").asString();
    }

    private static String email() {
        return UUID.randomUUID() + "@test.com";
    }

    private void expect(MockHttpServletRequestBuilder request, String token, int status) throws Exception {
        mvc.perform(request.header("Authorization", token)).andExpect(status().is(status));
    }

    private long firstId(String url, String token) throws Exception {
        String res = mvc.perform(get(url).header("Authorization", token)).andReturn().getResponse().getContentAsString();
        return json.readTree(res).get(0).get("id").asLong();
    }

    @Test
    void address_is_saved_once_and_only_owner_deletes_it() throws Exception {
        String buyer = login(email(), "BUYER");
        var save = post("/api/me/addresses").contentType(MediaType.APPLICATION_JSON).content(HOME);
        expect(save, buyer, 204);
        expect(save, buyer, 204);
        mvc.perform(get("/api/me/addresses").header("Authorization", buyer)).andExpect(jsonPath("$.length()").value(1));
        long id = firstId("/api/me/addresses", buyer);

        expect(delete("/api/me/addresses/" + id), login(email(), "BUYER"), 404);
        expect(delete("/api/me/addresses/" + id), login(email(), "SELLER"), 403);
        expect(delete("/api/me/addresses/" + id), buyer, 204);
    }

    @Test
    void wish_is_idempotent_hides_hidden_products_and_withdraw_erases_lists() throws Exception {
        String seller = login(email(), "SELLER");
        String res = mvc.perform(post("/api/products").header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"찜 상품\",\"price\":1000,\"stock\":1,\"flashSale\":false}"))
                .andReturn().getResponse().getContentAsString();
        long product = json.readTree(res).get("id").asLong();
        String email = email();
        String buyer = login(email, "BUYER");

        expect(put("/api/me/wishes/" + product), buyer, 204);
        expect(put("/api/me/wishes/" + product), buyer, 204);
        expect(put("/api/me/wishes/999999999"), buyer, 404);
        mvc.perform(get("/api/me/wishes").header("Authorization", buyer))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(product));
        mvc.perform(get("/api/me/wishes/" + product).header("Authorization", buyer))
                .andExpect(jsonPath("$.wished").value(true));
        expect(delete("/api/products/" + product), seller, 204);
        mvc.perform(get("/api/me/wishes").header("Authorization", buyer)).andExpect(jsonPath("$.length()").value(0));

        expect(post("/api/me/addresses").contentType(MediaType.APPLICATION_JSON).content(HOME), buyer, 204);
        expect(post("/api/me/withdraw").contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"password123\"}"), buyer, 204);
        // 남은 토큰은 이제 인증 단계에서 막힌다 (저장 쿼리의 탈퇴 회원 조건은 두 번째 방어선)
        expect(post("/api/me/addresses").contentType(MediaType.APPLICATION_JSON).content(HOME), buyer, 401);
        long left = jdbc.queryForObject("SELECT (SELECT count(*) FROM address a JOIN member m ON m.id = a.member_id "
                + "WHERE m.withdrawn_at IS NOT NULL) + (SELECT count(*) FROM wish w JOIN member m ON m.id = w.member_id "
                + "WHERE m.withdrawn_at IS NOT NULL)", Long.class);
        assertEquals(0, left);
    }
}
