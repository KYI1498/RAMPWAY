package com.project.rampway.auth.controller;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

// 계정 존재 여부와 무관하게 공개 복구 메일 요청을 출발지별로 제한한다.
@Component
public class RecoveryRequestLimit {
    // 단일 인스턴스 내 최근 1분 요청 수와 최대 추적 주소 수다.
    private static final int MAX_REQUESTS = 10;
    private static final int MAX_CLIENTS = 10_000;
    private final Map<String, Window> windows = new LinkedHashMap<>();

    // 계정별 제한은 DB에서 처리하며 이 제한에는 입력 이메일을 사용하지 않는다.
    public synchronized void check(String address) {
        Instant now = Instant.now();
        // 생성 시각 순서의 윈도우에서 만료 항목을 먼저 제거한다.
        var iterator = windows.values().iterator();
        while (iterator.hasNext() && !now.isBefore(iterator.next().expiresAt)) {
            iterator.remove();
        }
        Window window = windows.get(address);
        if (window == null && windows.size() < MAX_CLIENTS) {
            window = new Window(now.plusSeconds(60));
            windows.put(address, window);
        }
        if (window == null || window.count >= MAX_REQUESTS) {
            throw new ApiException(ErrorCode.RECOVERY_RATE_LIMIT);
        }
        window.count++;
    }

    // 고정 시간 구간 안에서 요청 횟수를 누적한다.
    private static final class Window {
        private final Instant expiresAt;
        private int count;

        private Window(Instant expiresAt) {
            this.expiresAt = expiresAt;
        }
    }
}
