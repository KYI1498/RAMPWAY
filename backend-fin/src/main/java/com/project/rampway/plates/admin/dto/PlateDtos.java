package com.project.rampway.plates.admin.dto;

import java.math.BigDecimal;
import java.time.Instant;
import tools.jackson.databind.JsonNode;

// plates 도메인의 공개 요청·응답 계약이다.
public final class PlateDtos {
    private PlateDtos() {}

    // 담당 범위에서 조회할 번호판 인식 요약이고 이미지 파일 경로는 노출하지 않는다.
    public record Recognition(Long id, String originalPlateNumber, String finalPlateNumber, BigDecimal confidence,
                              String status, Instant recognizedAt, JsonNode correctionHistory) {}
}
