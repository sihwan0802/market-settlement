package com.sihwan.market.question;

import org.springframework.transaction.annotation.Transactional;
import com.sihwan.market.notification.NotificationMapper;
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
import org.springframework.web.server.ResponseStatusException;

@RestController
public class QuestionController {

    public record Text(@NotBlank @Size(max = 1000) String content) {}

    private final QuestionMapper questions;
    private final NotificationMapper notifications;

    public QuestionController(QuestionMapper questions, NotificationMapper notifications) {
        this.notifications = notifications;
        this.questions = questions;
    }

    @GetMapping("/api/products/{productId}/questions")
    public List<QuestionMapper.Question> list(@PathVariable long productId,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return questions.findByProduct(productId, safeSize, Math.max(page, 0) * safeSize);
    }

    @PostMapping("/api/products/{productId}/questions")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public void ask(@AuthenticationPrincipal Jwt jwt, @PathVariable long productId, @Valid @RequestBody Text req) {
        if (questions.insert(memberId(jwt), productId, req.content().strip()) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "상품이 없습니다");
        }
        notifications.toSellerOfProduct(productId, "새 상품 문의가 등록되었습니다", "questions");
    }

    @GetMapping("/api/seller/questions")
    public List<QuestionMapper.Question> mine(@AuthenticationPrincipal Jwt jwt,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return questions.findForSeller(memberId(jwt), safeSize, Math.max(page, 0) * safeSize);
    }

    @PutMapping("/api/seller/questions/{id}/answer")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void answer(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody Text req) {
        if (questions.answer(memberId(jwt), id, req.content().strip()) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "문의가 없습니다");
        }
        notifications.toAsker(id, "문의에 답변이 달렸습니다");
    }

    private static long memberId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
