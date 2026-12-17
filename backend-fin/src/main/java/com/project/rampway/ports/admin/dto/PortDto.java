package com.project.rampway.ports.admin.dto;

import java.math.BigDecimal;

// 항구 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public final class PortDto {
    private PortDto() {}

    public record Write(
            String portCode,
            String name,
            String address,
            BigDecimal latitude,
            BigDecimal longitude,
            String phoneNumber,
            String description,
            String status,
            tools.jackson.databind.JsonNode equipmentConfig) {}
}
