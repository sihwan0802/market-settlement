package com.sihwan.market.settlement;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class AdminSettlementTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;

    private String login(String role) throws Exception {
        String email = UUID.randomUUID() + "@test.com";
        if ("ADMIN".equals(role)) {
            jdbc.update("INSERT INTO member (email, password_hash, name, role) VALUES (?, ?, 'a', 'ADMIN')",
                    email, encoder.encode("password123"));
        } else {
            mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(
                    "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"BUYER\"}".formatted(email)))
                    .andExpect(status().isCreated());
        }
        String res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(res).get("accessToken").asString();
    }

    @Test
    void daily_runs_settlement_and_checks_and_returns_the_report() throws Exception {
        String admin = login("ADMIN");
        mvc.perform(post("/api/admin/settlements/daily").param("date", "2019-01-01"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/admin/settlements/daily").param("date", "2019-01-01").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("SETTLEMENT_DAILY"))
                .andExpect(jsonPath("$.date").value("2019-01-01"))
                .andExpect(jsonPath("$.created").value(0))
                .andExpect(jsonPath("$.skipped").value(false))
                .andExpect(jsonPath("$.missing").isArray());
    }

    @Test
    void settlement_cannot_run_for_today_or_later() throws Exception {
        String admin = login("ADMIN");
        String today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).toString();
        for (String url : new String[] {"/api/admin/settlements", "/api/admin/settlements/daily"}) {
            mvc.perform(post(url).param("date", today).header("Authorization", admin)).andExpect(status().isBadRequest());
        }
    }

    @Test
    void seller_sees_only_own_settlements() throws Exception {
        String[] mine = {seller(), seller()};
        jdbc.update("INSERT INTO settlement (seller_id, settle_date, gross_sales, refund_amount, fee_rate, fee_amount, net_amount) "
                + "SELECT se.id, DATE '2018-03-01', 1000, 0, 0.1, 100, 900 FROM seller se JOIN member m ON m.id = se.member_id "
                + "WHERE m.email = ?", mine[0]);

        mvc.perform(get("/api/seller/settlements").header("Authorization", token(mine[0])))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].settleDate").value("2018-03-01"))
                .andExpect(jsonPath("$[0].netAmount").value(900));
        mvc.perform(get("/api/seller/settlements").header("Authorization", token(mine[1])))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/seller/settlements").header("Authorization", login("BUYER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void admin_approves_only_consistent_pending_settlements_once() throws Exception {
        String admin = login("ADMIN");
        String email = seller();
        // 원천 없이 금액만 있는 정산(불일치)과 0원 정산(일치)
        String insert = "INSERT INTO settlement (seller_id, settle_date, gross_sales, refund_amount, fee_rate, fee_amount, net_amount) "
                + "SELECT se.id, ?::date, ?, 0, 0, 0, ? FROM seller se JOIN member m ON m.id = se.member_id "
                + "WHERE m.email = ? RETURNING id";
        long wrong = jdbc.queryForObject(insert, Long.class, "2017-01-01", 1000, 1000, email);
        long fine = jdbc.queryForObject(insert, Long.class, "2017-01-02", 0, 0, email);

        mvc.perform(post("/api/admin/settlements/" + fine + "/approve").header("Authorization", login("BUYER")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/settlements/" + wrong + "/approve").header("Authorization", admin))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/admin/settlements/" + fine + "/approve").header("Authorization", admin))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/admin/settlements/" + fine + "/approve").header("Authorization", admin))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/admin/settlements/999999999/approve").header("Authorization", admin))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/settlements").header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].storeName").exists());
        mvc.perform(get("/api/admin/settlements/" + fine + "/items").header("Authorization", admin))
                .andExpect(status().isOk());
        mvc.perform(get("/api/admin/orders").header("Authorization", admin)).andExpect(status().isOk());
        mvc.perform(get("/api/admin/refunds").header("Authorization", admin)).andExpect(status().isOk());

        jdbc.update("DELETE FROM settlement WHERE id IN (?, ?)", wrong, fine); // 다른 정합성 테스트에 남기지 않는다
    }

    private String seller() throws Exception {
        String email = UUID.randomUUID() + "@test.com";
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(
                "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"SELLER\",\"storeName\":\"s\"}".formatted(email)))
                .andExpect(status().isCreated());
        return email;
    }

    private String token(String email) throws Exception {
        String res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(res).get("accessToken").asString();
    }

    @Test
    void only_admin_can_run_settlement_and_check_consistency() throws Exception {
        String buyer = login("BUYER");
        String admin = login("ADMIN");

        mvc.perform(post("/api/admin/settlements").param("date", "2019-01-01").header("Authorization", buyer))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/settlements").param("date", "2019-01-01"))
                .andExpect(status().isUnauthorized());

        mvc.perform(post("/api/admin/settlements").param("date", "2019-01-01").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.date").value("2019-01-01"))
                .andExpect(jsonPath("$.created").value(0));
        mvc.perform(get("/api/admin/settlements/inconsistent").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settlementIds").isArray());
        mvc.perform(get("/api/admin/settlements/missing").param("from", "2019-01-01").param("to", "2019-01-02")
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/admin/settlements/missing").param("from", "2019-01-01").param("to", "2019-01-02")
                        .header("Authorization", buyer))
                .andExpect(status().isForbidden());
    }
}
