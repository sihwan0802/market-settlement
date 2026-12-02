package com.sihwan.market.benefit;

import com.sihwan.market.benefit.CouponMapper.CouponRow;
import com.sihwan.market.benefit.CouponMapper.MyCoupon;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 구매자의 쿠폰·적립금과 관리자의 쿠폰 발행. */
@RestController
public class BenefitController {

    public record Register(@NotBlank @Pattern(regexp = "[A-Za-z0-9]{4,30}") String code) {}

    public record Points(long balance, List<PointMapper.Entry> history) {}

    public record NewCoupon(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9]{4,30}") String code,
            @NotBlank @Size(max = 100) String name,
            @NotNull @Pattern(regexp = "FIXED|PERCENT") String discountType,
            @Min(1) @Max(10_000_000) long value,
            @Min(0) @Max(10_000_000) long maxDiscount,
            @Min(0) @Max(100_000_000) long minOrderAmount,
            @NotNull LocalDate expiresOn,
            @Min(0) @Max(10_000_000) int maxIssue) {}

    public record Active(boolean active) {}

    private final CouponMapper coupons;
    private final PointMapper points;
    private final TransactionTemplate tx;

    public BenefitController(CouponMapper coupons, PointMapper points, TransactionTemplate tx) {
        this.coupons = coupons;
        this.points = points;
        this.tx = tx;
    }

    @GetMapping("/api/me/coupons")
    public List<MyCoupon> mine(@AuthenticationPrincipal Jwt jwt) {
        return coupons.findUsable(id(jwt));
    }

    /** 코드를 입력해 쿠폰을 받는다. 같은 쿠폰은 한 번만 받는다. */
    @PostMapping("/api/me/coupons")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void register(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Register req) {
        long memberId = id(jwt);
        CouponRow c = coupons.findByCode(req.code().toUpperCase())
                .filter(x -> x.active() && x.expiresAt().isAfter(java.time.OffsetDateTime.now()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "사용할 수 없는 쿠폰 코드입니다"));
        tx.executeWithoutResult(s -> {
            if (coupons.issue(c.id()) == 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "발급이 끝난 쿠폰입니다");
            }
            try {
                coupons.give(memberId, c.id());
            } catch (DuplicateKeyException e) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 등록한 쿠폰입니다");
            }
        });
    }

    @GetMapping("/api/me/points")
    public Points points(@AuthenticationPrincipal Jwt jwt) {
        long memberId = id(jwt);
        return new Points(points.balance(memberId), points.history(memberId));
    }

    @GetMapping("/api/admin/coupons")
    public List<CouponRow> all() {
        return coupons.findAll();
    }

    @PostMapping("/api/admin/coupons")
    @ResponseStatus(HttpStatus.CREATED)
    public CouponRow create(@Valid @RequestBody NewCoupon req) {
        if ("PERCENT".equals(req.discountType()) && req.value() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "정률 할인은 100%까지입니다");
        }
        String code = req.code().toUpperCase();
        try {
            coupons.insert(code, req.name().strip(), req.discountType(), req.value(), req.maxDiscount(),
                    req.minOrderAmount(), req.expiresOn(), req.maxIssue());
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 있는 쿠폰 코드입니다");
        }
        return coupons.findByCode(code).orElseThrow();
    }

    @PutMapping("/api/admin/coupons/{id}/active")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setActive(@PathVariable long id, @RequestBody Active req) {
        if (coupons.setActive(id, req.active()) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "쿠폰이 없습니다");
        }
    }

    private static long id(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
