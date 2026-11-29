package com.sihwan.market.settlement;

import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/seller/settlements")
public class SellerSettlementController {

    private final SettlementMapper mapper;

    public SellerSettlementController(SettlementMapper mapper) {
        this.mapper = mapper;
    }

    // ponytail: 최근 60건 고정. 더 오래된 정산을 볼 화면이 생기면 페이징을 붙인다
    @GetMapping
    public List<SettlementView> list(@AuthenticationPrincipal Jwt jwt) {
        return mapper.findByMember(Long.parseLong(jwt.getSubject()));
    }
}
