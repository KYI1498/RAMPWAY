package com.project.rampway.reservations.admin.dto;

import java.util.List;

// 현장 예약·차량 운영 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public record BookingOverview(
        List<BookingProgress> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        ChannelCounts channelCounts) {
    public record ChannelCounts(long online, long onsite) {}
}
