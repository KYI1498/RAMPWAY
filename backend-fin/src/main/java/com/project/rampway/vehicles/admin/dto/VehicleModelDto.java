package com.project.rampway.vehicles.admin.dto;

import java.math.BigDecimal;

// 표준 차량 제원 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public final class VehicleModelDto {
    private VehicleModelDto() {}

    public record Write(
            String manufacturer,
            String modelName,
            Integer modelYear,
            String trimName,
            String vehicleType,
            Integer lengthMm,
            Integer widthMm,
            Integer heightMm,
            BigDecimal curbWeightKg,
            BigDecimal maxWeightKg,
            Integer seatCount,
            String source) {}
}
