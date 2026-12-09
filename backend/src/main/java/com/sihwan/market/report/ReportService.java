package com.sihwan.market.report;

import com.sihwan.market.notification.NotificationMapper;
import com.sihwan.market.product.ProductService;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** 상품 신고. 관리자가 상품을 숨기면 그 상품의 열린 신고가 한꺼번에 처리된다. */
@Service
public class ReportService {

    private final ReportMapper reports;
    private final ProductService products;
    private final NotificationMapper notifications;

    public ReportService(ReportMapper reports, ProductService products, NotificationMapper notifications) {
        this.reports = reports;
        this.products = products;
        this.notifications = notifications;
    }

    public void report(long productId, long reporterId, String reason, String detail) {
        try {
            reports.insert(productId, reporterId, reason, detail);
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 신고한 상품입니다");
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "상품이 없습니다");
        }
    }

    public List<ReportMapper.Row> list(String status, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return reports.find(status, safeSize, Math.max(page, 0) * safeSize);
    }

    @Transactional
    public void dismiss(long id, long adminId) {
        List<Long> reporters = reports.closeOne(id, "DISMISSED", adminId);
        if (reporters.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "처리할 수 있는 신고가 아닙니다");
        }
        reporters.forEach(r -> notifications.toMember(r, "신고하신 상품을 검토했고 조치하지 않기로 했습니다", ""));
    }

    @Transactional
    public void block(long id, long adminId, String reason) {
        long productId = reports.findOpenProduct(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "처리할 수 있는 신고가 아닙니다"));
        products.block(productId, reason); // 이미 숨겨져 있어도 신고는 처리된 것으로 닫는다
        reports.closeAllOfProduct(productId, adminId)
                .forEach(r -> notifications.toMember(r, "신고하신 상품을 숨겼습니다. 알려 주셔서 감사합니다", ""));
    }
}
