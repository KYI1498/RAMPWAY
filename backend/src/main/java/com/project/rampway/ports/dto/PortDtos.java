package com.project.rampway.ports.dto;

import java.math.BigDecimal;

// ports 도메인의 공개 요청·응답 계약이다.
public final class PortDtos {
    private PortDtos() {}

    // 공개 화면에 표시하는 항구 정보이며 장비 설정은 제외한다.
    public record Summary(Long id, String portCode, String name, BigDecimal latitude,
                          BigDecimal longitude, String status) {}
}
