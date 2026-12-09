package com.sihwan.market.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class LoginLockTest {

    @Autowired MockMvc mvc;

    private String signup() throws Exception {
        String email = UUID.randomUUID() + "@test.com";
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(
                "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"BUYER\",\"storeName\":null}"
                        .formatted(email)));
        return email;
    }

    private int login(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void five_failures_lock_the_account_even_for_the_right_password() throws Exception {
        String email = signup();
        for (int i = 0; i < 5; i++) {
            assertEquals(401, login(email, "wrong-password"));
        }
        assertEquals(429, login(email, "password123"));
        assertEquals(200, login(signup(), "password123")); // 다른 계정은 영향이 없다
    }

    @Test
    void success_resets_the_failure_count() throws Exception {
        String email = signup();
        for (int i = 0; i < 4; i++) {
            assertEquals(401, login(email, "wrong-password"));
        }
        assertEquals(200, login(email, "password123"));
        for (int i = 0; i < 4; i++) {
            assertEquals(401, login(email, "wrong-password"));
        }
        assertEquals(200, login(email, "password123"));
    }
}
