package com.project.rampway.operation.dto;

import java.time.OffsetDateTime;

/** 차량 선적·하선 완료 상태와 운영 이벤트 식별자를 반환합니다. */
public record VehicleCompletion(long eventId, long reservationVehicleId, long voyageId, long voyageStopId,
                                String status, OffsetDateTime occurredAt) {
}
