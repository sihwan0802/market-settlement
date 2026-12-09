package com.sihwan.market.admin;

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

/** 공지와 사이트 전체 문의. */
@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class SupportTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @Test
    void admin_posts_notices_and_anyone_reads_them() throws Exception {
        String admin = login(adminEmail());
        String buyer = login(signup("BUYER"));
        String title = "점검 안내 " + UUID.randomUUID();

        send(post("/api/admin/notices"), buyer, "{\"title\":\"x\",\"body\":\"y\"}", 403);
        send(post("/api/admin/notices"), admin, "{\"title\":\"%s\",\"body\":\"새벽 점검\"}".formatted(title), 201);
        mvc.perform(get("/api/notices")).andExpect(status().isOk()).andExpect(jsonPath("$[0].title").value(title)); // 로그인 없이
        long id = jdbc.queryForObject("SELECT id FROM notice WHERE title = ?", Long.class, title);
        send(put("/api/admin/notices/" + id), admin, "{\"title\":\"수정\",\"body\":\"본문\"}", 204);
        send(delete("/api/admin/notices/" + id), admin, "", 204);
        send(delete("/api/admin/notices/" + id), admin, "", 404);
    }

    @Test
    void inquiry_is_answered_once_and_the_asker_is_notified() throws Exception {
        String email = signup("BUYER");
        String buyer = login(email);
        String admin = login(adminEmail());
        send(post("/api/me/inquiries"), null, "{\"title\":\"a\",\"body\":\"b\"}", 401);
        send(post("/api/me/inquiries"), buyer, "{\"title\":\"배송 문의\",\"body\":\"언제 오나요\"}", 201);
        long id = jdbc.queryForObject("SELECT i.id FROM inquiry i JOIN member m ON m.id = i.member_id WHERE m.email = ?", Long.class, email);

        send(post("/api/admin/inquiries/" + id + "/answer"), buyer, "{\"answer\":\"x\"}", 403);
        send(post("/api/admin/inquiries/" + id + "/answer"), admin, "{\"answer\":\"내일 도착합니다\"}", 204);
        send(post("/api/admin/inquiries/" + id + "/answer"), admin, "{\"answer\":\"다시\"}", 409);
        mvc.perform(get("/api/me/inquiries").header("Authorization", "Bearer " + buyer))
                .andExpect(jsonPath("$[0].status").value("ANSWERED")).andExpect(jsonPath("$[0].answer").value("내일 도착합니다"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM notification n JOIN member m ON m.id = n.member_id "
                + "WHERE m.email = ? AND n.message LIKE '%답변%'", Integer.class, email));
    }

    @Test
    void too_many_unanswered_inquiries_are_refused() throws Exception {
        String buyer = login(signup("BUYER"));
        for (int i = 0; i < 5; i++) {
            send(post("/api/me/inquiries"), buyer, "{\"title\":\"문의\",\"body\":\"내용\"}", 201);
        }
        send(post("/api/me/inquiries"), buyer, "{\"title\":\"문의\",\"body\":\"내용\"}", 429);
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
