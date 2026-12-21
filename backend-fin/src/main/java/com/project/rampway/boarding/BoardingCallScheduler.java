package com.project.rampway.boarding;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "rampway.boarding.enabled", havingValue = "true")
public class BoardingCallScheduler {
    private static final Logger log = LoggerFactory.getLogger(BoardingCallScheduler.class);
    private final BoardingCallService calls;
    public BoardingCallScheduler(BoardingCallService calls) { this.calls = calls; }

    @Scheduled(fixedDelay = 1000)
    public void tick() {
        if (!calls.schemaReady()) return;
        for (var row : calls.resumableStops()) {
            try {
                calls.start(((Number) row.get("actor")).longValue(), ((Number) row.get("stop")).longValue());
            } catch (RuntimeException failure) {
                log.warn("재배치 후 승선 호출 재개 실패: {}", failure.getMessage());
            }
        }
        for (long id : calls.activeIds()) {
            try {
                if (calls.advance(id)) calls.continueAfter(id);
            } catch (RuntimeException failure) {
                // 한 차량의 검증 실패가 다른 기항지의 호출을 막지 않게 한다.
                log.warn("승선 호출 {} 처리 실패: {}", id, failure.getMessage());
            }
        }
    }
}
