package com.sihwan.market.seller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 입점 신청 조회·재신청(판매자)과 심사(관리자). */
@RestController
public class SellerController {

    public record ApplicationRequest(String storeName, String businessNumber, String representative, String phone) {}

    public record RejectRequest(@NotBlank @Size(max = 200) String reason) {}

    private final SellerService service;

    public SellerController(SellerService service) {
        this.service = service;
    }

    @GetMapping("/api/seller/application")
    public SellerMapper.Application mine(@AuthenticationPrincipal Jwt jwt) {
        return service.mine(Long.parseLong(jwt.getSubject()));
    }

    @PutMapping("/api/seller/application")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resubmit(@AuthenticationPrincipal Jwt jwt, @RequestBody ApplicationRequest req) {
        service.resubmit(Long.parseLong(jwt.getSubject()), req.storeName(), req.businessNumber(), req.representative(),
                req.phone());
    }

    @GetMapping("/api/admin/sellers")
    public List<SellerMapper.Application> list(@RequestParam(defaultValue = "PENDING") String status,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "20") int size) {
        return service.list(status, page, size);
    }

    @PostMapping("/api/admin/sellers/{id}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approve(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        service.approve(id, Long.parseLong(jwt.getSubject()));
    }

    @PostMapping("/api/admin/sellers/{id}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reject(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody RejectRequest req) {
        service.reject(id, Long.parseLong(jwt.getSubject()), req.reason().strip());
    }
}
