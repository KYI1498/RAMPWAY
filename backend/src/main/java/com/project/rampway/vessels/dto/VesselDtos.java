package com.project.rampway.vessels.dto;

import java.math.BigDecimal;

// vessels 도메인의 공개 요청·응답 계약이다.
public final class VesselDtos {
    private VesselDtos() {}

    // 선박 요약 및 예매 정원을 반환한다.
    public record Summary(Long id, String vesselCode, String name, String vesselType, String operatorName,
                          String imageUrl, Integer maxPassengers, Integer maxVehicles, String status, Integer depthMm) {}

    // 운영 화면에 필요한 선박 규격을 mm와 kg 단위로 반환한다.
    public record Capacity(Long id, Integer lengthMm, Integer widthMm, BigDecimal maxVehicleWeightKg,
                           BigDecimal maxTotalLoadKg, BigDecimal onlineWeightRatio) {}
}
