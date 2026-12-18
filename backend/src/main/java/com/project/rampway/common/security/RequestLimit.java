package com.project.rampway.common.security;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/** 일정 시간 동안 허용하는 요청 횟수를 제한합니다. */
@Component
public class RequestLimit {
    private static final long WINDOW = Duration.ofMinutes(10).toNanos();
    private static final int MAX_BUCKETS = 20_000;
    private final Map<String, Bucket> buckets = new HashMap<>();
    private long lastCleanup = System.nanoTime();

    public synchronized boolean tryConsume(String key, int limit) {
        long now = System.nanoTime();
        if (now - lastCleanup >= WINDOW) {
            buckets.values().removeIf(bucket -> now - bucket.startedAt >= WINDOW);
            lastCleanup = now;
        }
        Bucket bucket = buckets.get(key);
        if (bucket == null || now - bucket.startedAt >= WINDOW) {
            if (bucket == null && buckets.size() >= MAX_BUCKETS) {
                return false;
            }
            bucket = new Bucket(now);
            buckets.put(key, bucket);
        }
        if (bucket.count >= limit) {
            return false;
        }
        bucket.count++;
        return true;
    }

    private static final class Bucket {
        private final long startedAt;
        private int count;

        private Bucket(long startedAt) {
            this.startedAt = startedAt;
        }
    }
}
