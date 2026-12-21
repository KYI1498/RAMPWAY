package com.project.rampway.vessels.admin.dto;

import java.math.BigDecimal;
import jakarta.validation.constraints.Positive;

import tools.jackson.databind.JsonNode;

// 선박 등록 요청에 필요한 입력 값을 정의한다.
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
            @Positive Integer depthMm,
            BigDecimal grossTonnage,
            Integer maxPassengers,
            Integer maxVehicles,
            BigDecimal maxVehicleWeightKg,
            BigDecimal maxTotalLoadKg,
            String description,
            String imageUrl,
            String status,
            BigDecimal onlineWeightRatio,
            JsonNode equipmentConfig
    ) {}
}
