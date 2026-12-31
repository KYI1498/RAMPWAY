package com.project.rampway.reservations.service;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;

// 운영자가 확인한 예약 중량만 사용하며 기본 중량을 추정해서 채우지 않는다.
@ConfigurationProperties("rampway.reservations.load")
public record ReservationLoadProperties(
        BigDecimal passengerWeightKg,
        // 차량과 여객 이외의 적재에 남겨 두는 공통 운영 예산이다.
        BigDecimal otherLoadKg
) {}
