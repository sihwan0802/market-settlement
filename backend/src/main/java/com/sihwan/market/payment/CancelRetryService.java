package com.sihwan.market.payment;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 자동 취소 요청이 실패해 CANCEL_REQUESTED로 남은 결제를 다시 취소한다.
 * 같은 결제 번호로 구매자가 다시 요청해야만 재시도되던 것을 서버가 알아서 하도록 한다.
 */
@Service
public class CancelRetryService {

    private static final Logger log = LoggerFactory.getLogger(CancelRetryService.class);

    private final PaymentMapper payments;
    private final PortOneClient portOne;
    private final int retryAfterMinutes;

    public CancelRetryService(PaymentMapper payments, PortOneClient portOne,
                              @Value("${app.payment.cancel-retry-after-minutes}") int retryAfterMinutes) {
        this.payments = payments;
        this.portOne = portOne;
        this.retryAfterMinutes = retryAfterMinutes;
    }

    @Scheduled(fixedDelayString = "${app.payment.cancel-retry-check-ms}")
    public void retryScheduled() {
        retry(retryAfterMinutes);
    }

    /** 취소를 끝낸 결제 수를 돌려준다. 방금 요청이 진행 중일 수 있어 minutes 넘게 남은 것만 본다. */
    public int retry(int minutes) {
        int done = 0;
        List<Payment> stuck = payments.findStuckCancels(minutes);
        for (Payment p : stuck) {
            try {
                // 취소는 됐는데 응답만 못 받은 경우는 다시 요청하면 거절되므로 PortOne 상태부터 본다
                PortOnePayment now = portOne.get(p.portonePaymentId());
                if (now.amount().cancelled() < p.amount()) {
                    portOne.cancel(p.portonePaymentId(), p.amount(), "주문을 결제할 수 없어 자동 취소");
                }
                payments.markCanceled(p.id());
                done++;
                log.info("결제 취소 재시도: {} 취소 완료", p.portonePaymentId());
            } catch (RuntimeException e) {
                log.warn("결제 취소 재시도: {} 실패, 다음에 다시 시도: {}", p.portonePaymentId(), e.toString());
            }
        }
        return done;
    }
}
