package com.sihwan.market.auth;

import com.sihwan.market.auth.AuthDtos.TokenRequest;
import com.sihwan.market.auth.AuthDtos.TokenResponse;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 카카오·구글 로그인. 브라우저가 이동하는 두 주소(login, callback)와 토큰 교환 하나. */
@RestController
@RequestMapping("/api/auth/oauth")
public class OAuthController {

    private static final Logger log = LoggerFactory.getLogger(OAuthController.class);
    private static final String STATE_COOKIE = "oauth_state";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final OAuthClient client;
    private final OAuthService oauth;
    private final String baseUrl;

    public OAuthController(OAuthClient client, OAuthService oauth, @Value("${app.base-url}") String baseUrl) {
        this.client = client;
        this.oauth = oauth;
        this.baseUrl = baseUrl;
    }

    /** 화면이 어떤 버튼을 보여줄지 알려 준다. */
    @GetMapping("/providers")
    public List<String> providers() {
        return client.enabled();
    }

    @GetMapping("/{provider}/login")
    public void login(@PathVariable String provider, HttpServletResponse res) throws IOException {
        String name = provider.toUpperCase();
        if (!client.isEnabled(name)) {
            fail(res, "사용할 수 없는 로그인 방식입니다");
            return;
        }
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        String state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        // 로그인을 시작한 브라우저가 맞는지 돌아올 때 확인한다 (남이 만든 링크로 끌려오는 것을 막는다)
        res.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(STATE_COOKIE, state)
                .httpOnly(true).secure(baseUrl.startsWith("https")).sameSite("Lax")
                .path("/api/auth/oauth").maxAge(600).build().toString());
        res.sendRedirect(client.authorizeUrl(name, state));
    }

    @GetMapping("/{provider}/callback")
    public void callback(@PathVariable String provider, @RequestParam(required = false) String code,
                         @RequestParam(required = false) String state, HttpServletRequest req,
                         HttpServletResponse res) throws IOException {
        String name = provider.toUpperCase();
        res.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(STATE_COOKIE, "").path("/api/auth/oauth").maxAge(0).build().toString());
        if (!client.isEnabled(name) || code == null || !stateMatches(req, state)) {
            fail(res, "로그인에 실패했습니다. 다시 시도해 주세요");
            return;
        }
        try {
            res.sendRedirect(baseUrl + "/#oauth/" + oauth.login(name, code));
        } catch (ResponseStatusException e) {
            fail(res, e.getReason());
        } catch (RuntimeException e) {
            log.warn("소셜 로그인 실패 provider={}: {}", name, e.toString());
            fail(res, "로그인에 실패했습니다. 다시 시도해 주세요");
        }
    }

    @PostMapping("/exchange")
    public TokenResponse exchange(@Valid @RequestBody TokenRequest req) {
        return oauth.exchange(req.token());
    }

    private static boolean stateMatches(HttpServletRequest req, String state) {
        if (state == null || req.getCookies() == null) {
            return false;
        }
        return Arrays.stream(req.getCookies()).filter(c -> STATE_COOKIE.equals(c.getName())).map(Cookie::getValue)
                .anyMatch(v -> MessageDigest.isEqual(v.getBytes(StandardCharsets.UTF_8), state.getBytes(StandardCharsets.UTF_8)));
    }

    private void fail(HttpServletResponse res, String message) throws IOException {
        res.sendRedirect(baseUrl + "/#oauth-failed/" + URLEncoder.encode(message, StandardCharsets.UTF_8).replace("+", "%20"));
    }
}
