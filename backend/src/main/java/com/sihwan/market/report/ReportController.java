package com.sihwan.market.report;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReportController {

    public record ReportRequest(@Pattern(regexp = "FAKE|ILLEGAL|SPAM|ETC") String reason,
                                @NotBlank @Size(max = 500) String detail) {}

    public record BlockRequest(@NotBlank @Size(max = 200) String reason) {}

    private final ReportService service;

    public ReportController(ReportService service) {
        this.service = service;
    }

    @PostMapping("/api/products/{id}/reports")
    @ResponseStatus(HttpStatus.CREATED)
    public void report(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody ReportRequest req) {
        service.report(id, Long.parseLong(jwt.getSubject()), req.reason(), req.detail().strip());
    }

    @GetMapping("/api/admin/reports")
    public List<ReportMapper.Row> list(@RequestParam(defaultValue = "OPEN") String status,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        return service.list(status, page, size);
    }

    @PostMapping("/api/admin/reports/{id}/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void dismiss(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        service.dismiss(id, Long.parseLong(jwt.getSubject()));
    }

    @PostMapping("/api/admin/reports/{id}/block")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void block(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody BlockRequest req) {
        service.block(id, Long.parseLong(jwt.getSubject()), req.reason().strip());
    }
}
