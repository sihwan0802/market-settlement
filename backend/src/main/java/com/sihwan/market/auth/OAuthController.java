package com.sihwan.market.auth;

import com.sihwan.market.auth.AuthDtos.LinkRequest;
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
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 카카오·구글 로그인과 계정 연결. 연결도 같은 callback 주소로 돌아오고, state로 구분한다. */
@RestController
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
    @GetMapping("/api/auth/oauth/providers")
    public List<String> providers() {
        return client.enabled();
    }

    @GetMapping("/api/auth/oauth/{provider}/login")
    public void login(@PathVariable String provider, HttpServletResponse res) throws IOException {
        String name = provider.toUpperCase();
        if (!client.isEnabled(name)) {
            fail(res, "사용할 수 없는 로그인 방식입니다");
            return;
        }
        res.sendRedirect(client.authorizeUrl(name, newState(res)));
    }

    /** 로그인 토큰은 페이지 이동에 실을 수 없어서, 먼저 이 API로 state를 받고 돌려준 주소로 이동한다. */
    @PostMapping("/api/me/oauth/{provider}/link")
    public Map<String, String> link(@PathVariable String provider, @AuthenticationPrincipal Jwt jwt,
                                    @RequestBody LinkRequest req, HttpServletResponse res) {
        String name = provider.toUpperCase();
        if (!client.isEnabled(name)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "사용할 수 없는 로그인 방식입니다");
        }
        String state = newState(res);
        oauth.startLink(Long.parseLong(jwt.getSubject()), req.password(), state);
        return Map.of("url", client.authorizeUrl(name, state));
    }

    // 시작한 브라우저가 맞는지 돌아올 때 확인한다 (남이 만든 링크로 끌려오는 것을 막는다)
    private String newState(HttpServletResponse res) {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        String state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        res.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(STATE_COOKIE, state)
                .httpOnly(true).secure(baseUrl.startsWith("https")).sameSite("Lax")
                .path("/api/auth/oauth").maxAge(600).build().toString());
        return state;
    }

    @GetMapping("/api/auth/oauth/{provider}/callback")
    public void callback(@PathVariable String provider, @RequestParam(required = false) String code,
                         @RequestParam(required = false) String state, HttpServletRequest req,
                         HttpServletResponse res) throws IOException {
        String name = provider.toUpperCase();
        res.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(STATE_COOKIE, "").path("/api/auth/oauth").maxAge(0).build().toString());
        if (!client.isEnabled(name) || code == null || !stateMatches(req, state)) {
            fail(res, "로그인에 실패했습니다. 다시 시도해 주세요");
            return;
        }
        Optional<Long> linker = oauth.takeLinker(state);
        String failRoute = linker.isPresent() ? "link-failed" : "oauth-failed";
        try {
            if (linker.isPresent()) {
                oauth.link(linker.get(), name, code);
                res.sendRedirect(baseUrl + "/#linked/" + name);
            } else {
                res.sendRedirect(baseUrl + "/#oauth/" + oauth.login(name, code));
            }
        } catch (ResponseStatusException e) {
            redirectWithMessage(res, failRoute, e.getReason());
        } catch (RuntimeException e) {
            log.warn("소셜 로그인 실패 provider={}: {}", name, e.toString());
            redirectWithMessage(res, failRoute, "소셜 로그인에 실패했습니다. 다시 시도해 주세요");
        }
    }

    @PostMapping("/api/auth/oauth/exchange")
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
        redirectWithMessage(res, "oauth-failed", message);
    }

    private void redirectWithMessage(HttpServletResponse res, String route, String message) throws IOException {
        res.sendRedirect(baseUrl + "/#" + route + "/" + URLEncoder.encode(message, StandardCharsets.UTF_8).replace("+", "%20"));
    }
}
