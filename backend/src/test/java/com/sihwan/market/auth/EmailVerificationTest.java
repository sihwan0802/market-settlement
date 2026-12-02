package com.sihwan.market.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sihwan.market.payment.PortOneClient;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 이메일 인증과 비밀번호 재설정. 메일은 가짜로 받아 링크의 토큰을 꺼낸다. */
@SpringBootTest(properties = "app.auth.verify-required=true")
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class EmailVerificationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean AuthMailer mailer;
    @MockitoBean PortOneClient portOne;

    private JsonNode send(MockHttpServletRequestBuilder request, String token, String body, int expected) throws Exception {
        if (token != null) {
            request.header("Authorization", token);
        }
        String res = mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
        return res.isEmpty() ? null : json.readTree(res);
    }

    private String signup(String email) throws Exception {
        send(post("/api/auth/signup"), null,
                "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"BUYER\"}".formatted(email), 201);
        return login(email, "password123");
    }

    private String login(String email, String password) throws Exception {
        return "Bearer " + send(post("/api/auth/login"), null,
                "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password), 200).get("accessToken").asString();
    }

    // 보낸 메일 본문에서 링크의 토큰을 꺼낸다
    private String lastToken(String marker, int calls) {
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(mailer, times(calls)).send(anyString(), anyString(), body.capture());
        String text = body.getValue();
        return text.substring(text.indexOf(marker) + marker.length()).strip();
    }

    @Test
    void unverified_member_cannot_order_until_the_link_is_used_once() throws Exception {
        String email = UUID.randomUUID() + "@test.com";
        String buyer = signup(email);
        String token = lastToken("#verify/", 1);

        String order = "{\"items\":[{\"productId\":1,\"quantity\":1}],"
                + "\"shipping\":{\"recipient\":\"a\",\"phone\":\"010-0000-0000\",\"address\":\"b\"}}";
        assertEquals(false, send(get("/api/me"), buyer, "", 200).get("emailVerified").asBoolean());
        send(post("/api/orders"), buyer, order, 403);

        send(post("/api/auth/email/verify"), null, "{\"token\":\"wrong\"}", 400);
        send(post("/api/auth/email/verify"), null, "{\"token\":\"%s\"}".formatted(token), 204);
        send(post("/api/auth/email/verify"), null, "{\"token\":\"%s\"}".formatted(token), 400); // 두 번은 안 된다
        assertEquals(true, send(get("/api/me"), buyer, "", 200).get("emailVerified").asBoolean());
        // 인증 뒤에는 403이 아니라 상품 검증(없는 상품)까지 간다
        assertTrue(mvc.perform(post("/api/orders").header("Authorization", buyer)
                .contentType(MediaType.APPLICATION_JSON).content(order)).andReturn().getResponse().getStatus() != 403);
    }

    @Test
    void expired_verification_link_is_rejected_and_resend_makes_a_new_one() throws Exception {
        String buyer = signup(UUID.randomUUID() + "@test.com");
        String old = lastToken("#verify/", 1);
        jdbc.update("UPDATE email_token SET expires_at = now() - interval '1 minute', created_at = now() - interval '2 minutes'");
        send(post("/api/auth/email/verify"), null, "{\"token\":\"%s\"}".formatted(old), 400);

        send(post("/api/me/email/resend"), buyer, "", 204);
        String fresh = lastToken("#verify/", 2);
        send(post("/api/auth/email/verify"), null, "{\"token\":\"%s\"}".formatted(fresh), 204);
    }

    @Test
    void password_reset_works_once_and_does_not_reveal_whether_the_email_exists() throws Exception {
        String email = UUID.randomUUID() + "@test.com";
        signup(email);

        send(post("/api/auth/password/forgot"), null, "{\"email\":\"nobody-%s@test.com\"}".formatted(UUID.randomUUID()), 204);
        verify(mailer, never()).send(anyString(), eq("[셈마켓] 비밀번호 재설정"), anyString());

        send(post("/api/auth/password/forgot"), null, "{\"email\":\"%s\"}".formatted(email), 204);
        send(post("/api/auth/password/forgot"), null, "{\"email\":\"%s\"}".formatted(email), 204); // 1분 안 재요청은 무시
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(mailer, times(1)).send(eq(email), eq("[셈마켓] 비밀번호 재설정"), body.capture());
        String text = body.getValue();
        String token = text.substring(text.indexOf("#reset/") + "#reset/".length()).strip();

        send(post("/api/auth/password/reset"), null, "{\"token\":\"%s\",\"newPassword\":\"short\"}".formatted(token), 400);
        send(post("/api/auth/password/reset"), null, "{\"token\":\"%s\",\"newPassword\":\"newpassword1\"}".formatted(token), 204);
        send(post("/api/auth/password/reset"), null, "{\"token\":\"%s\",\"newPassword\":\"another-pass1\"}".formatted(token), 400);

        send(post("/api/auth/login"), null, "{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email), 401);
        login(email, "newpassword1");
    }
}
