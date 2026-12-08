package com.sihwan.market.settlement;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.web.server.ResponseStatusException;

// TTL을 1초로 줄이고 일부러 느리게 돌려, 연장하면 중복 실행이 막히고 연장하지 않으면 풀리는지 본다
@SpringBootTest(properties = "app.settlement.lock-ttl-seconds=1")
@Import(com.sihwan.market.TestcontainersConfig.class)
class SettlementLockTest {

    @Autowired SettlementLock lock;

    private int secondRunWhileSlowJobRuns(LocalDate day, boolean renew) throws Exception {
        CompletableFuture<Integer> slow = CompletableFuture.supplyAsync(() -> lock.run(day, heartbeat -> {
            for (int i = 0; i < 8; i++) {   // 약 2.4초, TTL(1초)보다 길다
                if (renew) {
                    heartbeat.run();
                }
                sleep(300);
            }
            return 1;
        }));
        Thread.sleep(1800);                  // TTL이 지난 뒤에 두 번째 실행을 시도
        try {
            return lock.run(day, h -> 2);
        } catch (ResponseStatusException e) {
            return e.getStatusCode().value();
        } finally {
            slow.get();
        }
    }

    @Test
    void renewing_keeps_lock_past_ttl_but_without_it_the_lock_expires() throws Exception {
        assertEquals(409, secondRunWhileSlowJobRuns(LocalDate.of(2030, 1, 1), true));
        assertEquals(2, secondRunWhileSlowJobRuns(LocalDate.of(2030, 1, 2), false));
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
