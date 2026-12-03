package com.sihwan.market.auth;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/**
 * 카카오·구글과 주고받는 부분. 로그인 창 주소를 만들고, 돌아온 code로 사용자 정보를 가져온다.
 * 클라이언트 ID가 비어 있는 제공자는 쓸 수 없다.
 */
@Component
public class OAuthClient {

    /** 이메일은 제공자가 확인해 준 것만 담는다 (확인 안 된 이메일로 남의 계정에 붙는 것을 막기 위해). */
    public record Profile(String id, String email, String name) {}

    private record Provider(String authorizeUrl, String tokenUrl, String userUrl, String scope,
                            String clientId, String clientSecret) {}

    private final Map<String, Provider> providers;
    private final String baseUrl;
    private final RestClient http;

    public OAuthClient(@Value("${app.base-url}") String baseUrl,
                       @Value("${app.oauth.kakao.client-id:}") String kakaoId,
                       @Value("${app.oauth.kakao.client-secret:}") String kakaoSecret,
                       @Value("${app.oauth.google.client-id:}") String googleId,
                       @Value("${app.oauth.google.client-secret:}") String googleSecret) {
        this.baseUrl = baseUrl;
        this.providers = Map.of(
                "KAKAO", new Provider("https://kauth.kakao.com/oauth/authorize", "https://kauth.kakao.com/oauth/token",
                        "https://kapi.kakao.com/v2/user/me", "profile_nickname", kakaoId, kakaoSecret),
                "GOOGLE", new Provider("https://accounts.google.com/o/oauth2/v2/auth", "https://oauth2.googleapis.com/token",
                        "https://openidconnect.googleapis.com/v1/userinfo", "openid email profile", googleId, googleSecret));
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory();
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    public List<String> enabled() {
        return providers.entrySet().stream().filter(e -> !e.getValue().clientId().isBlank())
                .map(Map.Entry::getKey).sorted().toList();
    }

    public boolean isEnabled(String provider) {
        return enabled().contains(provider);
    }

    public String redirectUri(String provider) {
        return baseUrl + "/api/auth/oauth/" + provider.toLowerCase() + "/callback";
    }

    public String authorizeUrl(String provider, String state) {
        Provider p = providers.get(provider);
        return p.authorizeUrl() + "?response_type=code&client_id=" + enc(p.clientId())
                + "&redirect_uri=" + enc(redirectUri(provider)) + "&scope=" + enc(p.scope()) + "&state=" + enc(state);
    }

    public Profile fetchProfile(String provider, String code) {
        Provider p = providers.get(provider);
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("client_id", p.clientId());
        form.add("redirect_uri", redirectUri(provider));
        if (!p.clientSecret().isBlank()) {
            form.add("client_secret", p.clientSecret());
        }
        JsonNode token = http.post().uri(p.tokenUrl()).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form).retrieve().body(JsonNode.class);
        JsonNode user = http.get().uri(p.userUrl())
                .header("Authorization", "Bearer " + token.get("access_token").asString())
                .retrieve().body(JsonNode.class);
        return "KAKAO".equals(provider) ? kakao(user) : google(user);
    }

    // 카카오는 이메일 동의항목이 사업자 심사 대상이라 없을 수 있다. 확인된 이메일만 쓴다
    private static Profile kakao(JsonNode user) {
        JsonNode account = user.path("kakao_account");
        String email = account.path("is_email_valid").asBoolean(false) && account.path("is_email_verified").asBoolean(false)
                ? account.path("email").asString(null) : null;
        return new Profile(user.get("id").asString(), email, account.path("profile").path("nickname").asString(null));
    }

    private static Profile google(JsonNode user) {
        String email = user.path("email_verified").asBoolean(false) ? user.path("email").asString(null) : null;
        return new Profile(user.get("sub").asString(), email, user.path("name").asString(null));
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
