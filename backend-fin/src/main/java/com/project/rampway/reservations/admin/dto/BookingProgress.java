package com.project.rampway.reservations.admin.dto;

import com.project.rampway.reservations.admin.entity.BookingChannel;

// 현장 예약·차량 운영 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public record BookingProgress(
        long reservationId,
        String reservationNumber,
        String bookerType,
        String bookerName,
        String status,
        long boardingStopId,
        long alightingStopId,
        long passengerCount,
        long vehicleCount,
        BookingChannel bookingChannel) {}
