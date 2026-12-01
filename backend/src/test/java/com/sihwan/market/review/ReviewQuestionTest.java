package com.sihwan.market.review;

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
class ReviewQuestionTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    private String login(String role) throws Exception {
        String email = UUID.randomUUID() + "@test.com";
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(
                "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"김구매\",\"role\":\"%s\",\"storeName\":\"가게\"}"
                        .formatted(email, role))).andExpect(status().isCreated());
        String res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(res).get("accessToken").asString();
    }

    private void expect(MockHttpServletRequestBuilder request, String token, String body, int status) throws Exception {
        mvc.perform(request.header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(status));
    }

    private String body(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mvc.perform(request.header("Authorization", token)).andReturn().getResponse().getContentAsString();
    }

    private long product(String seller) throws Exception {
        String res = mvc.perform(post("/api/products").header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"p\",\"price\":1000,\"stock\":5,\"flashSale\":false}"))
                .andReturn().getResponse().getContentAsString();
        return json.readTree(res).get("id").asLong();
    }

    @Test
    void only_the_buyer_reviews_a_received_item_once() throws Exception {
        String buyer = login("BUYER");
        long product = product(login("SELLER"));
        String res = mvc.perform(post("/api/orders").header("Authorization", buyer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"productId\":%d,\"quantity\":1}]}".formatted(product)))
                .andReturn().getResponse().getContentAsString();
        long order = json.readTree(res).get("id").asLong();
        long item = json.readTree(body(get("/api/orders/" + order), buyer)).get("items").get(0).get("id").asLong();
        String url = "/api/orders/%d/items/%d/review".formatted(order, item);
        String review = "{\"rating\":4,\"content\":\"좋아요\"}";

        expect(post(url), buyer, review, 409); // 수령 전
        jdbc.update("UPDATE order_item SET delivery_status = 'DELIVERED' WHERE id = ?", item);
        expect(post(url), login("BUYER"), review, 404);
        expect(post(url), buyer, "{\"rating\":6,\"content\":\"x\"}", 400);
        expect(post(url), buyer, review, 201);
        expect(post(url), buyer, review, 409);

        mvc.perform(get("/api/products/" + product + "/reviews"))
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.average").value(4.0))
                .andExpect(jsonPath("$.reviews[0].author").value("김**"));
        mvc.perform(get("/api/orders/" + order).header("Authorization", buyer))
                .andExpect(jsonPath("$.items[0].reviewed").value(true));

        expect(delete(url), login("BUYER"), "", 404);
        expect(delete(url), buyer, "", 204);
        mvc.perform(get("/api/products/" + product + "/reviews")).andExpect(jsonPath("$.count").value(0));
    }

    @Test
    void buyer_asks_and_only_the_product_owner_answers() throws Exception {
        String seller = login("SELLER");
        long product = product(seller);
        String url = "/api/products/" + product + "/questions";
        String text = "{\"content\":\"언제 오나요\"}";

        expect(post(url), seller, text, 403);
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(text)).andExpect(status().isUnauthorized());
        expect(post("/api/products/999999999/questions"), login("BUYER"), text, 404);
        expect(post(url), login("BUYER"), text, 201);

        long id = json.readTree(body(get("/api/seller/questions"), seller)).get(0).get("id").asLong();
        String answer = "/api/seller/questions/" + id + "/answer";
        expect(put(answer), login("SELLER"), "{\"content\":\"남의 답\"}", 404);
        expect(put(answer), seller, "{\"content\":\"내일 갑니다\"}", 204);

        mvc.perform(get(url))
                .andExpect(jsonPath("$[0].answer").value("내일 갑니다"))
                .andExpect(jsonPath("$[0].author").value("김**"));
    }
}
