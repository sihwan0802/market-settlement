package com.sihwan.market.payment;

import com.sihwan.market.refund.RefundService;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/reconciliation")
public class AdminReconciliationController {

    public record ResolveRequest(@NotBlank @Size(max = 200) String memo) {}

    private final ReconciliationService service;
    private final ReconciliationMapper mapper;
    private final RefundService refunds;

    public AdminReconciliationController(ReconciliationService service, ReconciliationMapper mapper, RefundService refunds) {
        this.refunds = refunds;
        this.service = service;
        this.mapper = mapper;
    }

    @GetMapping
    public List<ReconciliationMapper.Mismatch> list() {
        return mapper.findRecent();
    }

    @PostMapping("/run")
    public ReconciliationService.Result run() {
        return service.run();
    }

    @PostMapping("/{id}/resolve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resolve(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody ResolveRequest req) {
        if (mapper.resolve(id, Long.parseLong(jwt.getSubject()), req.memo().strip()) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 닫힌 불일치입니다");
        }
    }

    @PostMapping("/{id}/reflect")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reflect(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        refunds.reflectConsoleCancel(id, Long.parseLong(jwt.getSubject()));
    }
}
