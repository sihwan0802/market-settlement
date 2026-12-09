package com.sihwan.market.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

/** 상품 신고: 한 번만 신고할 수 있고, 관리자가 숨기면 열린 신고가 모두 닫힌다. */
@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class ProductReportTest {

    private static final String REPORT = "{\"reason\":\"FAKE\",\"detail\":\"상품 설명과 다릅니다\"}";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @Test
    void reports_close_together_when_the_product_is_blocked() throws Exception {
        String seller = login(signup("SELLER"));
        long product = json.readTree(mvc.perform(post("/api/products").header("Authorization", "Bearer " + seller)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"가짜\",\"price\":1000,\"stock\":3,\"flashSale\":false}"))
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        String buyerA = signup("BUYER");
        String buyerB = signup("BUYER");
        String tokenA = login(buyerA);
        String admin = login(adminEmail());

        send(post("/api/products/" + product + "/reports"), seller, REPORT, 403);          // 구매자만
        send(post("/api/products/" + product + "/reports"), tokenA, "{\"reason\":\"X\",\"detail\":\"a\"}", 400);
        send(post("/api/products/999999/reports"), tokenA, REPORT, 404);
        send(post("/api/products/" + product + "/reports"), tokenA, REPORT, 201);
        send(post("/api/products/" + product + "/reports"), tokenA, REPORT, 409);          // 같은 사람은 한 번
        send(post("/api/products/" + product + "/reports"), login(buyerB), REPORT, 201);

        long first = jdbc.queryForObject("SELECT min(id) FROM product_report WHERE product_id = ?", Long.class, product);
        send(post("/api/admin/reports/" + first + "/block"), tokenA, "{\"reason\":\"x\"}", 403);
        send(post("/api/admin/reports/" + first + "/block"), admin, "{\"reason\":\"허위 광고\"}", 204);
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM product_report WHERE product_id = ? AND status = 'OPEN'", Integer.class, product));
        assertEquals(true, jdbc.queryForObject("SELECT blocked FROM product WHERE id = ?", Boolean.class, product));
        send(post("/api/admin/reports/" + first + "/block"), admin, "{\"reason\":\"허위 광고\"}", 409); // 이미 처리됨
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM notification n JOIN member m ON m.id = n.member_id "
                + "WHERE m.email = ? AND n.message LIKE '%숨겼습니다%'", Integer.class, buyerB));
    }

    @Test
    void dismissed_report_leaves_the_product_alone() throws Exception {
        String seller = login(signup("SELLER"));
        long product = json.readTree(mvc.perform(post("/api/products").header("Authorization", "Bearer " + seller)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"멀쩡\",\"price\":1000,\"stock\":3,\"flashSale\":false}"))
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        String buyer = signup("BUYER");
        send(post("/api/products/" + product + "/reports"), login(buyer), REPORT, 201);
        long id = jdbc.queryForObject("SELECT id FROM product_report WHERE product_id = ?", Long.class, product);

        send(post("/api/admin/reports/" + id + "/dismiss"), login(adminEmail()), "", 204);
        assertEquals("DISMISSED", jdbc.queryForObject("SELECT status FROM product_report WHERE id = ?", String.class, id));
        assertEquals(false, jdbc.queryForObject("SELECT blocked FROM product WHERE id = ?", Boolean.class, product));
    }

    private String signup(String role) throws Exception {
        String email = UUID.randomUUID() + "@test.com";
        send(post("/api/auth/signup"), null, "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"%s\",\"storeName\":\"가게\"}"
                .formatted(email, role), 201);
        return email;
    }

    private String adminEmail() throws Exception {
        String email = signup("BUYER");
        jdbc.update("UPDATE member SET role = 'ADMIN' WHERE email = ?", email);
        return email;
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
        mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().is(expected));
    }
}
