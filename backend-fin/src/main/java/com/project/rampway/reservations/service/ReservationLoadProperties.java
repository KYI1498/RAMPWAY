package com.project.rampway.reservations.service;

import java.math.BigDecimal;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

// 운영자가 확인한 예약 중량만 사용하며 기본 중량을 추정해서 채우지 않는다.
@ConfigurationProperties("rampway.reservations.load")
public record ReservationLoadProperties(
        BigDecimal passengerWeightKg,
        Map<Long, VesselLoad> vessels
) {
    // 선박별 차량 합계 한도와 차량·여객 외에 계산할 기타 적재 중량이다.
    public record VesselLoad(BigDecimal maxCombinedVehicleWeightKg, BigDecimal otherLoadKg) {}

    public ReservationLoadProperties {
        vessels = vessels == null ? Map.of() : Map.copyOf(vessels);
    }
}
