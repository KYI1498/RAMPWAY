package com.project.rampway.guest.service;

import com.project.rampway.guest.exception.GuestVerificationException;
import com.project.rampway.common.security.RequestLimit;
import org.springframework.stereotype.Component;

/** 이메일 인증 발송 및 검증 요청의 빈도를 제한합니다. */
@Component
class GuestVerificationRateLimiter {
    private final RequestLimit limits;

    GuestVerificationRateLimiter(RequestLimit limits) {
        this.limits = limits;
    }

    void consume(String key, int limit) {
        if (!limits.tryConsume("guest:" + key, limit)) {
            throw GuestVerificationException.rateLimited();
        }
    }
}
