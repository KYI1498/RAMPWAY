package com.project.rampway.vessels.admin.dto;

import java.math.BigDecimal;

// 선박 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public final class VesselDto {
    private VesselDto() {}

    public record Write(
            String vesselCode,
            String name,
            String registrationNumber,
            String vesselType,
            String operatorName,
            Integer lengthMm,
            Integer widthMm,
            BigDecimal grossTonnage,
            Integer maxPassengers,
            Integer maxVehicles,
            BigDecimal maxVehicleWeightKg,
            BigDecimal maxTotalLoadKg,
            String description,
            String imageUrl,
            String status,
            BigDecimal onlineWeightRatio) {}
}
