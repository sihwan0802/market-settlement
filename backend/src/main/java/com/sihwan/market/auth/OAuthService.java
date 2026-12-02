package com.sihwan.market.auth;

import com.sihwan.market.auth.AuthDtos.TokenResponse;
import com.sihwan.market.member.Member;
import com.sihwan.market.member.MemberMapper;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * 소셜 로그인. 처음 온 사람은 구매자로 가입시키고, 같은 이메일의 기존 계정에는 자동으로 붙이지 않는다.
 * 로그인 결과는 주소에 토큰을 싣지 않고 60초짜리 일회용 코드로 넘긴다.
 */
@Service
public class OAuthService {

    private static final Duration CODE_TTL = Duration.ofSeconds(60);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final OAuthClient client;
    private final MemberMapper members;
    private final AuthService auth;
    private final StringRedisTemplate redis;
    private final TransactionTemplate tx;

    public OAuthService(OAuthClient client, MemberMapper members, AuthService auth, StringRedisTemplate redis,
                        TransactionTemplate tx) {
        this.tx = tx;
        this.client = client;
        this.members = members;
        this.auth = auth;
        this.redis = redis;
    }

    /** code로 사용자를 찾거나 만들고, 화면이 토큰으로 바꿀 일회용 코드를 돌려준다. */
    public String login(String provider, String code) {
        OAuthClient.Profile profile = client.fetchProfile(provider, code);
        Member member = members.findByOauth(provider, profile.id()).orElseGet(() -> register(provider, profile));
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String oneTime = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        redis.opsForValue().set("oauth:code:" + oneTime, String.valueOf(member.id()), CODE_TTL);
        return oneTime;
    }

    /** 일회용 코드를 토큰으로 바꾼다. 꺼내면서 지우므로 두 번은 못 쓴다. */
    public TokenResponse exchange(String oneTime) {
        String memberId = redis.opsForValue().getAndDelete("oauth:code:" + oneTime);
        Member member = Optional.ofNullable(memberId).map(Long::parseLong).flatMap(members::findActiveById)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "만료되었거나 이미 사용한 로그인입니다"));
        return auth.tokenFor(member);
    }

    private Member register(String provider, OAuthClient.Profile profile) {
        // 확인된 이메일이 이미 가입돼 있으면 합치지 않는다 (이메일 주인인지 우리가 알 수 없다)
        if (profile.email() != null && members.findByEmail(profile.email()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "이미 이메일로 가입된 계정입니다. 이메일로 로그인해 주세요");
        }
        String email = profile.email() != null ? profile.email()
                : provider.toLowerCase() + "-" + profile.id() + "@oauth.invalid";
        String name = profile.name() == null || profile.name().isBlank() ? "회원" : profile.name().strip();
        try {
            // 비밀번호 해시 '!'는 어떤 비밀번호와도 맞지 않는다 (소셜 계정은 비밀번호로 로그인하지 않는다)
            String shortName = name.substring(0, Math.min(name.length(), 50));
            return tx.execute(s -> {
                long id = members.insertMember(email, "!", shortName, "BUYER");
                members.markVerified(id); // 제공자가 본인 확인을 했다
                members.insertOauth(id, provider, profile.id());
                return members.findActiveById(id).orElseThrow();
            });
        } catch (DuplicateKeyException e) {
            // 같은 사람이 동시에 처음 로그인한 경우: 먼저 만들어진 계정을 쓴다
            return members.findByOauth(provider, profile.id())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "이미 가입된 이메일입니다"));
        }
    }
}
