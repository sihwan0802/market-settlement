package com.sihwan.market.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

/** 소셜 로그인: 카카오·구글과의 통신은 가짜로 두고 우리 쪽 흐름(상태 확인, 가입, 계정 연결, 일회용 코드)을 본다. */
@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class OAuthTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean OAuthClient client;

    private void enableBoth() {
        when(client.enabled()).thenReturn(List.of("GOOGLE", "KAKAO"));
        when(client.isEnabled(anyString())).thenAnswer(i -> List.of("GOOGLE", "KAKAO").contains(i.getArgument(0)));
        when(client.authorizeUrl(anyString(), anyString())).thenAnswer(i -> "https://provider.test/auth?state=" + i.getArgument(1));
    }

    // login으로 상태 쿠키를 받고, 그 쿠키와 같은 state로 콜백을 부른다. 리다이렉트 주소를 돌려준다
    private String loginAndCallback(String provider) throws Exception {
        MvcResult start = mvc.perform(get("/api/auth/oauth/%s/login".formatted(provider))).andExpect(status().isFound()).andReturn();
        String state = start.getResponse().getRedirectedUrl().split("state=")[1];
        Cookie cookie = start.getResponse().getCookie("oauth_state");
        assertNotNull(cookie);
        assertEquals(state, cookie.getValue());
        return mvc.perform(get("/api/auth/oauth/%s/callback".formatted(provider)).param("code", "c").param("state", state)
                .cookie(new Cookie("oauth_state", state))).andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
    }

    private String exchange(String oneTime, int expected) throws Exception {
        return mvc.perform(post("/api/auth/oauth/exchange").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\"}".formatted(oneTime))).andExpect(status().is(expected))
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void first_login_signs_up_a_verified_buyer_and_the_code_works_once() throws Exception {
        enableBoth();
        String id = "g-" + UUID.randomUUID();
        when(client.fetchProfile(eq("GOOGLE"), anyString()))
                .thenReturn(new OAuthClient.Profile(id, id + "@gmail.test", "홍길동"));

        assertEquals("[\"GOOGLE\",\"KAKAO\"]", mvc.perform(get("/api/auth/oauth/providers")).andReturn().getResponse().getContentAsString());

        String redirect = loginAndCallback("google");
        assertTrue(redirect.contains("/#oauth/"), redirect);
        String oneTime = redirect.substring(redirect.indexOf("/#oauth/") + "/#oauth/".length());

        String token = json.readTree(exchange(oneTime, 200)).get("accessToken").asString();
        exchange(oneTime, 400); // 두 번은 안 된다
        var me = json.readTree(mvc.perform(get("/api/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals("BUYER", me.get("role").asString());
        assertEquals(true, me.get("emailVerified").asBoolean());

        // 같은 소셜 계정으로 다시 오면 새로 만들지 않고 같은 회원이다
        String again = loginAndCallback("google");
        assertTrue(again.contains("/#oauth/"), again);
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM member_oauth WHERE provider_user_id = ?", Long.class, id));
        // 소셜 계정은 비밀번호로 로그인할 수 없다
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s@gmail.test\",\"password\":\"!\"}".formatted(id))).andExpect(status().isUnauthorized());
    }

    @Test
    void social_member_withdraws_without_a_password_but_a_password_member_cannot() throws Exception {
        enableBoth();
        String id = "g-" + UUID.randomUUID();
        when(client.fetchProfile(eq("GOOGLE"), anyString()))
                .thenReturn(new OAuthClient.Profile(id, id + "@gmail.test", "탈퇴"));
        String redirect = loginAndCallback("google");
        withdraw(exchange(redirect.substring(redirect.indexOf("/#oauth/") + 8), 200), 204);
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM member_oauth WHERE provider_user_id = ?", Long.class, id));

        String email = UUID.randomUUID() + "@test.com";
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(
                "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"BUYER\"}".formatted(email)))
                .andExpect(status().isCreated());
        withdraw(mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                .andReturn().getResponse().getContentAsString(), 403);
    }

    // 비밀번호 없이 탈퇴를 요청한다
    private void withdraw(String tokenResponse, int expected) throws Exception {
        String token = json.readTree(tokenResponse).get("accessToken").asString();
        mvc.perform(post("/api/me/withdraw").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().is(expected));
    }

    @Test
    void password_member_links_google_and_then_logs_in_as_the_same_member() throws Exception {
        enableBoth();
        String email = UUID.randomUUID() + "@test.com";
        String id = "g-" + UUID.randomUUID();
        // 소셜 이메일이 가입 이메일과 같아도, 직접 연결하면 된다
        when(client.fetchProfile(eq("GOOGLE"), anyString())).thenReturn(new OAuthClient.Profile(id, email, "연결"));
        String token = signup(email);

        startLink(token, "wrong-password", 403);
        assertTrue(linkAndCallback(token).endsWith("/#linked/GOOGLE"));

        String redirect = loginAndCallback("google");
        String social = json.readTree(exchange(redirect.substring(redirect.indexOf("/#oauth/") + 8), 200)).get("accessToken").asString();
        assertEquals(memberId(token), memberId(social));

        // 한 소셜 계정은 다른 회원에게 붙지 않는다
        String other = linkAndCallback(signup(UUID.randomUUID() + "@test.com"));
        assertTrue(other.contains("/#link-failed/"), other);
    }

    private String signup(String email) throws Exception {
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(
                "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"BUYER\"}".formatted(email)))
                .andExpect(status().isCreated());
        return json.readTree(mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                .andReturn().getResponse().getContentAsString()).get("accessToken").asString();
    }

    private MvcResult startLink(String token, String password, int expected) throws Exception {
        return mvc.perform(post("/api/me/oauth/google/link").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"%s\"}".formatted(password)))
                .andExpect(status().is(expected)).andReturn();
    }

    private String linkAndCallback(String token) throws Exception {
        Cookie cookie = startLink(token, "password123", 200).getResponse().getCookie("oauth_state");
        return mvc.perform(get("/api/auth/oauth/google/callback").param("code", "c").param("state", cookie.getValue())
                .cookie(cookie)).andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
    }

    private long memberId(String token) throws Exception {
        return json.readTree(mvc.perform(get("/api/me").header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getContentAsString()).get("memberId").asLong();
    }

    @Test
    void wrong_state_is_rejected_and_same_email_account_is_not_merged() throws Exception {
        enableBoth();
        mvc.perform(get("/api/auth/oauth/google/callback").param("code", "c").param("state", "forged")
                        .cookie(new Cookie("oauth_state", "other")))
                .andExpect(status().isFound());
        String forged = mvc.perform(get("/api/auth/oauth/google/callback").param("code", "c").param("state", "forged"))
                .andReturn().getResponse().getRedirectedUrl();
        assertTrue(forged.contains("/#oauth-failed/"), forged);

        String email = UUID.randomUUID() + "@test.com";
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(
                "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"BUYER\"}".formatted(email)))
                .andExpect(status().isCreated());
        when(client.fetchProfile(eq("GOOGLE"), anyString()))
                .thenReturn(new OAuthClient.Profile("g-" + UUID.randomUUID(), email, "남"));
        String redirect = loginAndCallback("google");
        assertTrue(redirect.contains("/#oauth-failed/"), redirect);
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM member_oauth o JOIN member m ON m.id = o.member_id WHERE m.email = ?",
                Long.class, email));
    }

    @Test
    void kakao_without_a_verified_email_gets_a_placeholder_email() throws Exception {
        enableBoth();
        String id = String.valueOf(System.nanoTime());
        when(client.fetchProfile(eq("KAKAO"), anyString())).thenReturn(new OAuthClient.Profile(id, null, null));
        assertTrue(loginAndCallback("kakao").contains("/#oauth/"));
        assertEquals("kakao-" + id + "@oauth.invalid",
                jdbc.queryForObject("SELECT m.email FROM member m JOIN member_oauth o ON o.member_id = m.id WHERE o.provider_user_id = ?",
                        String.class, id));
    }
}
