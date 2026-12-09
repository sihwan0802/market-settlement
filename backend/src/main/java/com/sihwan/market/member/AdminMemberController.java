package com.sihwan.market.member;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 관리자의 회원 조회와 정지. 정지하면 로그인과 이미 발급한 토큰이 모두 막힌다. */
@RestController
public class AdminMemberController {

    public record SuspendRequest(@NotBlank @Size(max = 200) String reason) {}

    private final AdminMemberMapper members;

    public AdminMemberController(AdminMemberMapper members) {
        this.members = members;
    }

    @GetMapping("/api/admin/members")
    public List<AdminMemberMapper.Row> list(@RequestParam(required = false) String q,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        String pattern = q == null || q.isBlank() ? null
                : "%" + q.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return members.find(pattern, safeSize, Math.max(page, 0) * safeSize);
    }

    @PostMapping("/api/admin/members/{id}/suspend")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void suspend(@PathVariable long id, @Valid @RequestBody SuspendRequest req) {
        if (members.suspend(id, req.reason().strip()) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "정지할 수 없는 회원입니다(관리자, 탈퇴, 이미 정지)");
        }
    }

    @PostMapping("/api/admin/members/{id}/unsuspend")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unsuspend(@PathVariable long id) {
        if (members.unsuspend(id) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "정지된 회원이 아닙니다");
        }
    }
}
