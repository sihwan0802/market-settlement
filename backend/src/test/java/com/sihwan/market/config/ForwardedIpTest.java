package com.sihwan.market.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;

// 실제 서버를 띄워, 프록시가 넘긴 X-Forwarded-For가 요청 제한의 IP로 쓰이는지 본다
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "app.rate-limit.login-limit=1")
@Import(com.sihwan.market.TestcontainersConfig.class)
class ForwardedIpTest {

    @LocalServerPort int port;
    @Autowired StringRedisTemplate redis;

    @BeforeEach
    void clear() {
        redis.delete(redis.keys("rate:*"));
    }

    private int login(String clientIp) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/auth/login"))
                .header("Content-Type", "application/json").header("X-Forwarded-For", clientIp)
                .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"x@test.com\",\"password\":\"password123\"}")).build();
        return HttpClient.newHttpClient().send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void each_forwarded_ip_has_its_own_login_limit() throws Exception {
        assertEquals(401, login("203.0.113.1"));
        assertEquals(429, login("203.0.113.1"));
        assertEquals(401, login("203.0.113.2"));
    }
}
