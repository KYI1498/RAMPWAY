package com.project.rampway.reservations.admin.dto;

import java.time.OffsetDateTime;

// 현장 예약·차량 운영 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public record VehicleCompletion(
        long eventId,
        long reservationVehicleId,
        long voyageId,
        long voyageStopId,
        String status,
        OffsetDateTime occurredAt,
        tools.jackson.databind.JsonNode transitEvent) {
    public VehicleCompletion(long eventId, long reservationVehicleId, long voyageId, long voyageStopId,
                             String status, OffsetDateTime occurredAt) {
        this(eventId, reservationVehicleId, voyageId, voyageStopId, status, occurredAt, null);
    }
    // 기존 본문 voyageStopId는 그대로 필수이며 plateLogId는 명시적으로 인식을 선택할 때만 보낸다.
    public record Request(@jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Positive Long voyageStopId,
                          @jakarta.validation.constraints.Positive Long plateLogId) {}
    public record YardSpace(@jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Positive Long voyageStopId,
                            @jakarta.validation.constraints.Size(max=50) String code) {}
}
