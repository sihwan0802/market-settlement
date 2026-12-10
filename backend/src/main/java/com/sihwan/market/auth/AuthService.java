package com.sihwan.market.auth;

import com.sihwan.market.auth.AuthDtos.LoginRequest;
import com.sihwan.market.auth.AuthDtos.PasswordChangeRequest;
import com.sihwan.market.auth.AuthDtos.SignupRequest;
import com.sihwan.market.auth.AuthDtos.TokenResponse;
import com.sihwan.market.member.BuyerListMapper;
import com.sihwan.market.member.Member;
import com.sihwan.market.member.MemberMapper;
import com.sihwan.market.product.ProductService;
import com.sihwan.market.seller.SellerMapper;
import com.sihwan.market.seller.SellerService;
import java.time.Duration;
import java.time.Instant;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthService {

    private static final Duration TOKEN_TTL = Duration.ofHours(1);

    private final MemberMapper members;
    private final TokenVersionCache tokenVersions;
    private final BuyerListMapper buyerLists;
    private final PasswordEncoder encoder;
    private final JwtEncoder jwtEncoder;
    private final SellerService sellers;
    private final SellerMapper sellerMapper;
    private final ProductService products;
    private final LoginLock loginLock;

    public AuthService(MemberMapper members, BuyerListMapper buyerLists, PasswordEncoder encoder, JwtEncoder jwtEncoder,
                       SellerService sellers, SellerMapper sellerMapper, ProductService products, LoginLock loginLock,
                       TokenVersionCache tokenVersions) {
        this.tokenVersions = tokenVersions;
        this.loginLock = loginLock;
        this.sellers = sellers;
        this.sellerMapper = sellerMapper;
        this.products = products;
        this.members = members;
        this.buyerLists = buyerLists;
        this.encoder = encoder;
        this.jwtEncoder = jwtEncoder;
    }

    @Transactional
    public long signup(SignupRequest req) {
        boolean seller = "SELLER".equals(req.role());
        if (seller && (req.storeName() == null || req.storeName().isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "판매자는 storeName이 필요합니다");
        }
        try {
            long memberId = members.insertMember(req.email(), encoder.encode(req.password()), req.name(), req.role());
            if (seller) {
                sellers.register(memberId, req.storeName(), req.businessNumber(), req.representative(), req.phone());
            }
            return memberId;
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 가입된 이메일입니다");
        }
    }

    @Transactional
    public void changePassword(long memberId, PasswordChangeRequest req) {
        Member m = verifiedMember(memberId, req.currentPassword());
        if (req.currentPassword().equals(req.newPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "새 비밀번호가 기존과 같습니다");
        }
        members.updatePassword(m.id(), encoder.encode(req.newPassword()));
        tokenVersions.evictAfterCommit(m.id());
    }

    @Transactional
    public void withdraw(long memberId, String password) {
        Member m = confirmOwner(memberId, password);
        if ("ADMIN".equals(m.role())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "관리자는 탈퇴할 수 없습니다");
        }
        if ("SELLER".equals(m.role())) {
            sellerMapper.withdrawBlocker(m.id()).ifPresent(reason -> {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "탈퇴할 수 없습니다: " + reason);
            });
            products.hideAllOfSeller(m.id());
            sellerMapper.eraseContact(m.id());
        } else if (members.hasUnshippedOrder(m.id())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "발송 전인 주문이 있어 탈퇴할 수 없습니다");
        }
        members.eraseShipping(m.id());
        buyerLists.deleteAddresses(m.id());
        buyerLists.deleteWishes(m.id());
        members.deleteOauth(m.id()); // 소셜 계정 연결도 끊는다
        members.withdraw(m.id());
        tokenVersions.evictAfterCommit(m.id());
    }

    /** 되돌리기 어려운 작업 전의 본인 확인. 소셜 계정은 비밀번호가 없어서 로그인 토큰만으로 확인한다. */
    public Member confirmOwner(long memberId, String password) {
        return members.findActiveById(memberId).filter(found -> !hasPassword(found))
                .orElseGet(() -> verifiedMember(memberId, password));
    }

    /** 소셜 로그인으로 가입한 계정은 비밀번호 해시가 '!'다. */
    public boolean hasPassword(long memberId) {
        return members.findActiveById(memberId).map(AuthService::hasPassword).orElse(false);
    }

    private static boolean hasPassword(Member m) {
        return !"!".equals(m.passwordHash());
    }

    private Member verifiedMember(long memberId, String password) {
        return members.findActiveById(memberId)
                .filter(found -> password != null && encoder.matches(password, found.passwordHash()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "비밀번호가 올바르지 않습니다"));
    }

    public TokenResponse login(LoginRequest req) {
        loginLock.check(req.email());
        Member m = members.findByEmail(req.email())
                .filter(found -> encoder.matches(req.password(), found.passwordHash()))
                .orElseThrow(() -> {
                    loginLock.fail(req.email());
                    return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 올바르지 않습니다");
                });
        loginLock.reset(req.email());
        return tokenFor(m);
    }

    public TokenResponse tokenFor(Member m) {
        if (members.isSuspended(m.id())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "정지된 계정입니다");
        }
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(String.valueOf(m.id()))
                .claim("role", m.role())
                .claim("ver", members.activeTokenVersion(m.id()).orElse(0))
                .issuedAt(now)
                .expiresAt(now.plus(TOKEN_TTL))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return new TokenResponse(jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue());
    }
}
