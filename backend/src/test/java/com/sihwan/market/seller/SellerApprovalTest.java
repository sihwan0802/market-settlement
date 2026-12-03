package com.sihwan.market.seller;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 입점 심사: 승인 전에는 상품을 올릴 수 없고, 반려되면 고쳐서 다시 낸다. */
@SpringBootTest(properties = "app.seller.approval-required=true")
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class SellerApprovalTest {

    private static final String VALID_NUMBER = "123-45-67891";
    private static final String PRODUCT = "{\"name\":\"컵\",\"price\":1000,\"stock\":1,\"flashSale\":false}";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @Test
    void seller_sells_only_after_approval() throws Exception {
        String email = UUID.randomUUID() + "@test.com";
        signup(email, "SELLER", "123-45-67890", 400); // 검증번호가 틀림
        signup(email, "SELLER", VALID_NUMBER, 201);   // 앞의 실패가 회원을 남기지 않았다
        String seller = login(email);
        send(post("/api/products"), seller, PRODUCT, 403);

        String adminEmail = UUID.randomUUID() + "@test.com";
        signup(adminEmail, "BUYER", "", 201);
        jdbc.update("UPDATE member SET role = 'ADMIN' WHERE email = ?", adminEmail);
        String admin = login(adminEmail);

        long id = application(seller).get("id").asLong();
        send(post("/api/admin/sellers/" + id + "/approve"), seller, "{}", 403);
        String resubmit = "{\"storeName\":\"새가게\",\"businessNumber\":\"%s\",\"representative\":\"대표\",\"phone\":\"010-0000-0000\"}"
                .formatted(VALID_NUMBER);
        send(put("/api/seller/application"), seller, resubmit, 409); // 심사 중에는 못 바꾼다
        send(post("/api/admin/sellers/" + id + "/reject"), admin, "{\"reason\":\"서류 확인\"}", 204);
        assertEquals("REJECTED", application(seller).get("status").asString());
        send(post("/api/admin/sellers/" + id + "/approve"), admin, "{}", 409);

        send(put("/api/seller/application"), seller, resubmit, 204);
        send(post("/api/admin/sellers/" + id + "/approve"), admin, "{}", 204);
        send(post("/api/products"), seller, PRODUCT, 201);
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM notification n JOIN member m ON m.id = n.member_id WHERE m.email = ?",
                Integer.class, email));
    }

    private void signup(String email, String role, String businessNumber, int expected) throws Exception {
        send(post("/api/auth/signup"), null, ("{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"%s\","
                + "\"storeName\":\"가게\",\"businessNumber\":\"%s\",\"representative\":\"대표\",\"phone\":\"010-0000-0000\"}")
                .formatted(email, role, businessNumber), expected);
    }

    private String login(String email) throws Exception {
        return json.readTree(mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                .andReturn().getResponse().getContentAsString()).get("accessToken").asString();
    }

    private JsonNode application(String token) throws Exception {
        return json.readTree(mvc.perform(get("/api/seller/application").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private void send(MockHttpServletRequestBuilder request, String token, String body, int expected) throws Exception {
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().is(expected));
    }
}
