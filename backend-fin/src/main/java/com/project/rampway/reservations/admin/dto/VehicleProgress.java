package com.project.rampway.reservations.admin.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

// 현장 예약·차량 운영 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public record VehicleProgress(
        long reservationVehicleId,
        long reservationId,
        String reservationNumber,
        long boardingStopId,
        long alightingStopId,
        String plateNumber,
        String vehicleType,
        String vehicleModelName,
        String vehicleTrimName,
        String status,
        String yardState,
        String scaleCode,
        BigDecimal actualWeightKg,
        OffsetDateTime checkedInAt,
        OffsetDateTime loadedAt,
        OffsetDateTime unloadedAt,
        Integer loadingOrder,
        Integer unloadingOrder,
        Long vesselDeckId,
        BigDecimal xMm,
        BigDecimal yMm,
        Integer rotationDeg) {}
