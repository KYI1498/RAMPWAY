package com.project.rampway.reservations.admin.dto;

import java.math.BigDecimal;

// 현장 예약·차량 운영 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public record ScaleStatus(
        String code,
        String state,
        Long reservationVehicleId,
        String plateNumber,
        BigDecimal actualWeightKg) {}
