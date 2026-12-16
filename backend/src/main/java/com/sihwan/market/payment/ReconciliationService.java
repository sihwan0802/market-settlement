package com.sihwan.market.payment;

import com.sihwan.market.notification.NotificationMapper;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * PG 대사: 우리 DB의 결제·환불을 PortOne 기록과 맞춰 본다. 콘솔에서 직접 취소한 건처럼 DB가 모르는 변화를 찾는다.
 * 고치지는 않고 기록해서 알린다. 안 닫힌 불일치가 있는 결제가 든 정산은 확정할 수 없다.
 */
@Service
public class ReconciliationService {

    static final int DAYS = 7;
    private static final String PREFIX = "PG 대사에서 불일치가";
    private static final Set<String> PAID_STATUSES = Set.of("PAID", "PARTIAL_CANCELLED", "CANCELLED");
    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);

    private final ReconciliationMapper mapper;
    private final PortOneClient portOne;
    private final NotificationMapper notifications;
    private final AtomicBoolean running = new AtomicBoolean();

    public record Result(int checked, int mismatched, int failed) {}

    public ReconciliationService(ReconciliationMapper mapper, PortOneClient portOne, NotificationMapper notifications) {
        this.mapper = mapper;
        this.portOne = portOne;
        this.notifications = notifications;
    }

    @Scheduled(cron = "0 30 0 * * *", zone = "Asia/Seoul") // 01:00 정산 전
    public void daily() {
        log.info("PG 대사: {}", run());
    }

    public Result run() {
        if (!running.compareAndSet(false, true)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "대사가 이미 실행 중입니다");
        }
        try {
            int checked = 0;
            int mismatched = 0;
            int failed = 0;
            for (var target : mapper.findTargets(DAYS)) {
                try {
                    Boolean matched = check(target);
                    if (matched != null) {
                        checked++;
                        mismatched += matched ? 0 : 1;
                    }
                } catch (RuntimeException e) {
                    failed++; // 조회 실패는 불일치가 아니다. 다음 실행에서 다시 본다
                    log.warn("PG 대사 확인 실패 (결제 {}): {}", target.id(), e.getMessage());
                }
            }
            if (mismatched > 0) {
                notifications.toAdminsOnce(PREFIX, PREFIX + " " + mismatched + "건 있습니다", "admin-reconciliation", 6);
            }
            return new Result(checked, mismatched, failed);
        } finally {
            running.set(false);
        }
    }

    /** 일치하면 true, 불일치면 false, 환불 처리 중이라 건너뛰면 null. */
    private Boolean check(ReconciliationMapper.Target target) {
        PortOnePayment pg;
        try {
            pg = portOne.get(target.portonePaymentId());
        } catch (ResponseStatusException e) {
            if (e.getStatusCode() != HttpStatus.NOT_FOUND) {
                throw e;
            }
            pg = null;
        }
        // PG를 조회한 뒤에 읽어야 그사이 끝난 환불을 놓치지 않는다
        var refunded = mapper.findRefunded(target.id());
        if (refunded.busy()) {
            return null;
        }
        boolean matched = true;
        if (pg == null) {
            matched = false;
            mapper.record(target.id(), "NOT_FOUND", target.amount(), null);
        } else if (!PAID_STATUSES.contains(pg.status())) {
            matched = false;
            mapper.record(target.id(), "STATUS", target.amount(), null);
        } else {
            if (pg.amount().total() != target.amount()) {
                matched = false;
                mapper.record(target.id(), "AMOUNT", target.amount(), pg.amount().total());
            }
            if (pg.amount().cancelled() != refunded.refunded()) {
                matched = false;
                mapper.record(target.id(), "CANCELLED", refunded.refunded(), pg.amount().cancelled());
            }
        }
        if (matched) {
            mapper.closeMatched(target.id());
        }
        return matched;
    }
}
