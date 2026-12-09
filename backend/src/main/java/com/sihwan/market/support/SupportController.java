package com.sihwan.market.support;

import com.sihwan.market.notification.NotificationMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 공지(관리자가 올리고 누구나 본다)와 사이트 전체 문의(회원이 남기고 관리자가 답한다). */
@RestController
public class SupportController {

    private static final int MAX_OPEN_INQUIRIES = 5;

    public record NoticeRequest(@NotBlank @Size(max = 100) String title, @NotBlank @Size(max = 2000) String body) {}

    public record InquiryRequest(@NotBlank @Size(max = 100) String title, @NotBlank @Size(max = 1000) String body) {}

    public record AnswerRequest(@NotBlank @Size(max = 1000) String answer) {}

    private final SupportMapper support;
    private final NotificationMapper notifications;

    public SupportController(SupportMapper support, NotificationMapper notifications) {
        this.support = support;
        this.notifications = notifications;
    }

    @GetMapping("/api/notices")
    public List<SupportMapper.Notice> notices(@RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "20") int size) {
        return support.findNotices(safe(size), Math.max(page, 0) * safe(size));
    }

    @PostMapping("/api/admin/notices")
    @ResponseStatus(HttpStatus.CREATED)
    public void createNotice(@Valid @RequestBody NoticeRequest req) {
        support.insertNotice(req.title().strip(), req.body().strip());
    }

    @PutMapping("/api/admin/notices/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateNotice(@PathVariable long id, @Valid @RequestBody NoticeRequest req) {
        found(support.updateNotice(id, req.title().strip(), req.body().strip()), "공지가 없습니다");
    }

    @DeleteMapping("/api/admin/notices/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteNotice(@PathVariable long id) {
        found(support.deleteNotice(id), "공지가 없습니다");
    }

    @PostMapping("/api/me/inquiries")
    @ResponseStatus(HttpStatus.CREATED)
    public void ask(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody InquiryRequest req) {
        long memberId = Long.parseLong(jwt.getSubject());
        if (support.countOpen(memberId) >= MAX_OPEN_INQUIRIES) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "답변 대기 중인 문의가 너무 많습니다");
        }
        support.insertInquiry(memberId, req.title().strip(), req.body().strip());
    }

    @GetMapping("/api/me/inquiries")
    public List<SupportMapper.Inquiry> mine(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "20") int size) {
        return support.findByMember(Long.parseLong(jwt.getSubject()), safe(size), Math.max(page, 0) * safe(size));
    }

    @GetMapping("/api/admin/inquiries")
    public List<SupportMapper.Inquiry> inquiries(@RequestParam(defaultValue = "OPEN") String status,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "20") int size) {
        return support.findByStatus(status, safe(size), Math.max(page, 0) * safe(size));
    }

    @PostMapping("/api/admin/inquiries/{id}/answer")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void answer(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody AnswerRequest req) {
        List<Long> asker = support.answer(id, req.answer().strip(), Long.parseLong(jwt.getSubject()));
        if (asker.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "답변할 수 있는 문의가 아닙니다");
        }
        notifications.toMember(asker.get(0), "문의에 답변이 달렸습니다", "inquiries");
    }

    private static int safe(int size) {
        return Math.min(Math.max(size, 1), 100);
    }

    private static void found(int updated, String message) {
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, message);
        }
    }
}
