package com.sihwan.market.auth;

import com.sihwan.market.member.Member;
import com.sihwan.market.member.MemberMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** 이메일 인증과 비밀번호 재설정. 메일의 링크에는 토큰 원문이 있고, DB에는 해시만 있다. */
@Service
public class EmailTokenService {

    private static final int VERIFY_MINUTES = 24 * 60;
    private static final int RESET_MINUTES = 30;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final EmailTokenMapper tokens;
    private final MemberMapper members;
    private final TokenVersionCache tokenVersions;
    private final AuthMailer mailer;
    private final PasswordEncoder encoder;
    private final String baseUrl;

    public EmailTokenService(EmailTokenMapper tokens, MemberMapper members, AuthMailer mailer,
                             PasswordEncoder encoder, @Value("${app.base-url}") String baseUrl, TokenVersionCache tokenVersions) {
        this.tokenVersions = tokenVersions;
        this.tokens = tokens;
        this.members = members;
        this.mailer = mailer;
        this.encoder = encoder;
        this.baseUrl = baseUrl;
    }

    /** 가입 직후나 다시 보내기. 1분 안에 이미 보냈으면 보내지 않는다. */
    public void sendVerification(long memberId) {
        Member m = members.findActiveById(memberId).orElse(null);
        if (m == null || members.isVerified(memberId) || tokens.sentRecently(memberId, "VERIFY")) {
            return;
        }
        String token = issue(memberId, "VERIFY", VERIFY_MINUTES);
        mailer.send(m.email(), "[셈마켓] 이메일 인증",
                "아래 링크를 눌러 이메일을 인증해 주세요. 24시간 안에 사용할 수 있습니다.\n\n"
                        + baseUrl + "/#verify/" + token);
    }

    /** 가입된 이메일인지 알려주지 않기 위해 결과는 항상 같다. */
    public void sendReset(String email) {
        members.findByEmail(email).ifPresent(m -> {
            if (members.findActiveById(m.id()).isEmpty() || tokens.sentRecently(m.id(), "RESET")) {
                return;
            }
            String token = issue(m.id(), "RESET", RESET_MINUTES);
            mailer.send(m.email(), "[셈마켓] 비밀번호 재설정",
                    "아래 링크에서 새 비밀번호를 정해 주세요. 30분 안에 한 번만 사용할 수 있습니다.\n"
                            + "요청하지 않았다면 이 메일을 무시해 주세요.\n\n" + baseUrl + "/#reset/" + token);
        });
    }

    @Transactional
    public void verify(String token) {
        long memberId = tokens.consume(hash(token), "VERIFY")
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "만료되었거나 이미 사용한 링크입니다"));
        members.markVerified(memberId);
    }

    /** 링크가 맞으면 비밀번호를 바꾸고, 남은 재설정 링크도 모두 못 쓰게 한다. */
    @Transactional
    public void reset(String token, String newPassword) {
        long memberId = tokens.consume(hash(token), "RESET")
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "만료되었거나 이미 사용한 링크입니다"));
        if (members.updatePassword(memberId, encoder.encode(newPassword)) == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "탈퇴한 회원입니다");
        }
        tokens.invalidate(memberId, "RESET");
        tokenVersions.evictAfterCommit(memberId);
        // 메일 링크로 비밀번호를 바꿀 수 있었다는 것은 이메일 주인이라는 뜻이다
        members.markVerified(memberId);
    }

    private String issue(long memberId, String type, int minutes) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tokens.invalidate(memberId, type);
        tokens.insert(memberId, type, hash(token), minutes);
        return token;
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
