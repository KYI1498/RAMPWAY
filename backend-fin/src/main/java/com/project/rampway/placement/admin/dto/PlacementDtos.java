package com.project.rampway.placement.admin.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.util.List;
import tools.jackson.databind.JsonNode;

// placement 도메인의 공개 요청·응답 계약이다.
public final class PlacementDtos {
    private PlacementDtos() {}

    // 수동 배치 수정 계약의 좌표 단위는 mm이고 회전은 0도로 고정한다.
    public record Position(@NotNull @Positive Long deckId, @NotNull Integer xMm, @NotNull Integer yMm,
                           Integer rotationDeg, @NotNull Boolean isFixed,
                           Integer loadingOrder, Integer unloadingOrder, @NotNull @Positive Integer revision) {
        public Position {
            rotationDeg = 0;
        }
    }

    // 배치안 조회에 버전, 후보 순위, 검증 결과를 제공한다.
    public record Plan(Long id, int version, int revision, String executionMode, Short candidateRank,
                       BigDecimal score, BigDecimal utilizationRate, List<Position> placements,
                       JsonNode validationResult) {}
}
