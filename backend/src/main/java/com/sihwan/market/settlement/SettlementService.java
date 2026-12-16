package com.sihwan.market.settlement;

import com.sihwan.market.notification.NotificationMapper;
import org.springframework.http.HttpStatus;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SettlementService {

    private static final Logger log = LoggerFactory.getLogger(SettlementService.class);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final int ITEM_BATCH = 1000;

    private final SettlementMapper mapper;
    private final TransactionTemplate tx;
    private final SettlementLock lock;
    private final Timer runTimer;
    private final SettlementNotifier notifier;
    private final NotificationMapper notifications;

    public SettlementService(SettlementMapper mapper, TransactionTemplate tx, SettlementLock lock, MeterRegistry meters,
                             SettlementNotifier notifier, NotificationMapper notifications) {
        this.notifications = notifications;
        this.lock = lock;
        this.notifier = notifier;
        this.runTimer = Timer.builder("settlement.run").description("정산 한 번(하루치)의 소요 시간").register(meters);
        this.mapper = mapper;
        this.tx = tx;
    }

    @Scheduled(cron = "0 0 1 * * *", zone = "Asia/Seoul")
    public void settleYesterday() {
        runDaily(LocalDate.now(KST).minusDays(1));
    }

    /** 정산, 정합성 검사, 누락 검사를 하고 결과를 알림으로 보낸다. 매일 01:00 작업과 같다. */
    public Map<String, Object> runDaily(LocalDate date) {
        int created = 0;
        boolean skipped = false;
        try {
            created = settle(date);
        } catch (ResponseStatusException e) {
            if (e.getStatusCode() != HttpStatus.CONFLICT) {
                throw e;
            }
            skipped = true;
            log.info("정산 건너뜀: {}", e.getReason()); // 다른 서버가 이미 실행 중
        }
        List<Long> bad = findInconsistent(date.minusDays(6), date);
        if (!bad.isEmpty()) {
            log.error("정산 정합성 오류: settlement id {}", bad);
        }
        // 서버가 죽어 있었던 날 등 정산 행이 통째로 빠진 경우를 일주일 치 확인한다
        List<MissingSettlement> missing = findMissing(date.minusDays(6), date);
        if (!missing.isEmpty()) {
            log.error("정산 누락: {}", missing);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", "SETTLEMENT_DAILY");
        result.put("date", date.toString());
        result.put("created", created);
        result.put("skipped", skipped);
        result.put("inconsistentIds", bad);
        result.put("missing", missing);
        result.put("ok", !skipped && bad.isEmpty() && missing.isEmpty());
        notifier.send(result);
        return result;
    }

    /** 정산 날짜 전체를 검사한다. 결제 전체를 훑으므로 데이터가 쌓이면 느려진다 */
    public List<Long> findInconsistent() {
        return mapper.findInconsistentIds(null, null);
    }

    /** 정산 날짜가 기간(포함)인 정산만 검사한다. 비우면 그쪽은 제한하지 않는다 */
    public List<Long> findInconsistent(LocalDate from, LocalDate to) {
        return mapper.findInconsistentIds(from, to);
    }

    /** 기간(포함, KST) 안에서 결제나 환불이 있었는데 정산이 없는 (판매자, 날짜). 오늘은 아직 정산 전이라 넣지 않는다. */
    public List<MissingSettlement> findMissing(LocalDate fromDate, LocalDate toDate) {
        return mapper.findMissing(fromDate.atStartOfDay(KST).toOffsetDateTime(),
                toDate.plusDays(1).atStartOfDay(KST).toOffsetDateTime());
    }

    /** 해당 날짜(KST)의 판매자별 정산을 만든다. 이미 있는 판매자는 건너뛰므로 다시 실행해도 안전하다. */
    public int settle(LocalDate date) {
        // 하루가 끝나기 전에 정산하면 그 뒤의 판매가 어느 정산에도 들어가지 않는다
        if (!date.isBefore(LocalDate.now(KST))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "정산은 지난 날짜만 실행할 수 있습니다");
        }
        return lock.run(date, heartbeat -> runTimer.record(() -> doSettle(date, heartbeat)));
    }

    private int doSettle(LocalDate date, Runnable heartbeat) {
        OffsetDateTime from = date.atStartOfDay(KST).toOffsetDateTime();
        OffsetDateTime to = date.plusDays(1).atStartOfDay(KST).toOffsetDateTime();
        Map<Long, List<SettlementLine>> sales = group(mapper.findSales(from, to));
        Map<Long, List<SettlementLine>> refunds = group(mapper.findRefunds(from, to));
        Set<Long> sellerIds = new TreeSet<>(sales.keySet());
        sellerIds.addAll(refunds.keySet());
        Map<Long, BigDecimal> feeRates = mapper.findFeeRates().stream()
                .collect(Collectors.toMap(SellerFee::id, SellerFee::feeRate));
        int created = 0;
        for (long sellerId : sellerIds) {
            heartbeat.run();
            if (Boolean.TRUE.equals(tx.execute(s -> settleSeller(sellerId, date, feeRates.get(sellerId),
                    sales.getOrDefault(sellerId, List.of()), refunds.getOrDefault(sellerId, List.of()))))) {
                created++;
            }
        }
        return created;
    }

    private static Map<Long, List<SettlementLine>> group(List<SellerLine> lines) {
        return lines.stream().collect(Collectors.groupingBy(SellerLine::sellerId,
                Collectors.mapping(l -> new SettlementLine(l.id(), l.amount(), l.shipping(), l.type()), Collectors.toList())));
    }

    private boolean settleSeller(long sellerId, LocalDate date, BigDecimal feeRate,
                                 List<SettlementLine> sales, List<SettlementLine> refunds) {
        long gross = sales.stream().mapToLong(SettlementLine::amount).sum();
        long refund = refunds.stream().mapToLong(SettlementLine::amount).sum();
        // 배송비는 수수료를 떼지 않는다
        long shipping = sales.stream().mapToLong(SettlementLine::shipping).sum()
                - refunds.stream().mapToLong(SettlementLine::shipping).sum();
        long fee = BigDecimal.valueOf(gross - refund - shipping).multiply(feeRate)
                .setScale(0, RoundingMode.FLOOR).longValueExact();
        Long id = mapper.insertIfAbsent(sellerId, date, gross, refund, feeRate, fee, gross - refund - fee, shipping);
        if (id == null) {
            return false;
        }
        // 환불은 음수로 담는다. 한 번에 1000행씩 넣어 건건 insert의 왕복을 줄인다
        List<SettlementLine> items = new ArrayList<>(sales);
        refunds.forEach(l -> items.add(new SettlementLine(l.id(), -l.amount(), l.shipping(), l.type())));
        for (int i = 0; i < items.size(); i += ITEM_BATCH) {
            mapper.insertItems(id, items.subList(i, Math.min(i + ITEM_BATCH, items.size())));
        }
        return true;
    }

    public List<AdminSettlementView> findAll(int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return mapper.findAll(safeSize, Math.max(page, 0) * safeSize);
    }

    public List<SettlementSource> findSources(long id) {
        requireExists(id);
        return mapper.findSources(id);
    }

    /** 원천과 금액이 맞는 정산만 확정한다. 확정한 사람과 시각을 남긴다. */
    public void approve(long id, long adminId) {
        requireExists(id);
        LocalDate day = mapper.findSettleDate(id);
        if (findInconsistent(day, day).contains(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "원천 금액과 맞지 않아 확정할 수 없습니다");
        }
        if (mapper.hasPgMismatch(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "PG 대사 불일치가 있는 결제가 들어 있어 확정할 수 없습니다");
        }
        tx.executeWithoutResult(s -> {
            if (mapper.approve(id, adminId) == 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 확정된 정산입니다");
            }
            notifications.toSellerOfSettlement(id, "정산이 확정되었습니다", "settlements");
        });
    }

    private void requireExists(long id) {
        if (mapper.findStatus(id) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "정산이 없습니다");
        }
    }
}
