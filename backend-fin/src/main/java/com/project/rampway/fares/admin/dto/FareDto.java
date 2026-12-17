package com.project.rampway.fares.admin.dto;

// 운임 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public final class FareDto {
    private FareDto() {}

    public record Write(
            Long departurePortId,
            Long arrivalPortId,
            String fareType,
            String category,
            Long amount,
            String status) {}
}
