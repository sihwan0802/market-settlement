package com.sihwan.market.auth;

import com.sihwan.market.auth.AuthDtos.ForgotRequest;
import com.sihwan.market.auth.AuthDtos.LoginRequest;
import com.sihwan.market.auth.AuthDtos.PasswordChangeRequest;
import com.sihwan.market.auth.AuthDtos.ResetRequest;
import com.sihwan.market.auth.AuthDtos.SignupRequest;
import com.sihwan.market.auth.AuthDtos.TokenRequest;
import com.sihwan.market.auth.AuthDtos.TokenResponse;
import com.sihwan.market.auth.AuthDtos.WithdrawRequest;
import com.sihwan.market.member.MemberMapper;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthController {

    private final AuthService auth;
    private final EmailTokenService emailTokens;
    private final MemberMapper members;
    private final TokenVersionCache tokenVersions;

    public AuthController(AuthService auth, EmailTokenService emailTokens, MemberMapper members,
                          TokenVersionCache tokenVersions) {
        this.tokenVersions = tokenVersions;
        this.auth = auth;
        this.emailTokens = emailTokens;
        this.members = members;
    }

    @PostMapping("/api/auth/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public void signup(@Valid @RequestBody SignupRequest req) {
        emailTokens.sendVerification(auth.signup(req)); // 메일이 안 가도 가입은 성공. 나중에 다시 보낼 수 있다
    }

    @PostMapping("/api/auth/email/verify")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void verify(@Valid @RequestBody TokenRequest req) {
        emailTokens.verify(req.token());
    }

    @PostMapping("/api/auth/password/forgot")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void forgot(@Valid @RequestBody ForgotRequest req) {
        emailTokens.sendReset(req.email().strip());
    }

    @PostMapping("/api/auth/password/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@Valid @RequestBody ResetRequest req) {
        emailTokens.reset(req.token(), req.newPassword());
    }

    @PostMapping("/api/me/email/resend")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resend(@AuthenticationPrincipal Jwt jwt) {
        emailTokens.sendVerification(Long.parseLong(jwt.getSubject()));
    }

    @PostMapping("/api/auth/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest req) {
        return auth.login(req);
    }

    @PostMapping("/api/me/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@AuthenticationPrincipal Jwt jwt) {
        long id = Long.parseLong(jwt.getSubject());
        members.bumpTokenVersion(id);
        tokenVersions.evictAfterCommit(id);
    }

    @PutMapping("/api/me/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PasswordChangeRequest req) {
        auth.changePassword(Long.parseLong(jwt.getSubject()), req);
    }

    @PostMapping("/api/me/withdraw")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdraw(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody WithdrawRequest req) {
        auth.withdraw(Long.parseLong(jwt.getSubject()), req.password());
    }

    @GetMapping("/api/me")
    public Map<String, Object> me(@AuthenticationPrincipal Jwt jwt) {
        long id = Long.parseLong(jwt.getSubject());
        return Map.of("memberId", id, "role", jwt.getClaimAsString("role"), "emailVerified", members.isVerified(id),
                "hasPassword", auth.hasPassword(id), "linked", members.findProviders(id));
    }
}
