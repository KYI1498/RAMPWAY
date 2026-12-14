package com.project.rampway.operation.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 기항지 차량의 대기·계근·선적·하선 진행 정보와 배치 순서를 반환합니다. */
public record VehicleProgress(long reservationVehicleId, long reservationId, String reservationNumber,
                              long boardingStopId, long alightingStopId, String plateNumber, String vehicleType,
                              String status, String yardState, String scaleCode, BigDecimal actualWeightKg,
                              OffsetDateTime checkedInAt, OffsetDateTime loadedAt, OffsetDateTime unloadedAt,
                              Integer loadingOrder, Integer unloadingOrder, Long vesselDeckId, Integer xMm, Integer yMm,
                              Integer rotationDeg) {
}
